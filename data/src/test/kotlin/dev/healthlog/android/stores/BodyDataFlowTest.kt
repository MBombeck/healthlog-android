package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.NutrientReadRepository
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxPayloadCiphering.CipherError
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.UserThresholdsRepository
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore
import dev.healthlog.android.screens.glp1.TitrationLadderStore
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.StringCatalogue
import java.io.File
import java.time.Instant
import okio.ByteString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Writing without a network, taking a delete back, and what outlives the end of the app. */
class BodyDataFlowTest : StoreTest() {
    @get:Rule
    val folder = TemporaryFolder()

    private val at: Instant = Instant.parse("2026-12-23T08:00:00Z")

    private fun version(text: String) = InMemoryUserDefaults(mapOf(KnownServerVersion.defaultsKey to text))

    private fun row(id: String, type: String, value: Double) =
        """{"id":"$id","type":"$type","value":$value,"unit":"kg","measuredAt":"2026-12-23T08:00:00.000Z","source":"MANUAL"}"""

    private fun replay(therapy: MedicationTherapyLogRepository = MedicationTherapyLogRepository(world.api, world.outbox)) = OutboxReplayService(
        outbox = world.outbox,
        medicationsRepo = MedicationsRepository(world.api, world.outbox),
        currentUserProvider = { "hermetic-user" },
        measurementsRepo = MeasurementsRepository(world.api, outbox = world.outbox),
        userThresholdsRepo = UserThresholdsRepository(world.api, world.outbox),
        therapyLogRepo = therapy,
        labsRepo = LabsRepository(world.api, world.outbox),
        customMetricsRepo = CustomMetricsRepository(world.api, world.outbox),
        nutrientReadRepo = NutrientReadRepository(world.api, world.outbox),
    )

    // MARK: - Readings

    @Test
    fun `a reading taken without the server is corrected or withdrawn where it waits`() = onMain {
        server.answer = { Answer(503) }
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox))
        suspend fun capture(value: Double) =
            store.captureReturningOutcome(MetricKind.weight, MeasurementValue.Scalar(value), note = null, recordedAt = at)
        assertEquals(MedicationsStore.WriteOutcome.Queued, capture(80.0))
        val first = store.recent.single()
        assertTrue(first.id, first.id.startsWith("local-"))
        assertTrue(store.update(first, value = MeasurementValue.Scalar(81.5), recordedAt = at, note = "after sport"))
        assertEquals(MedicationsStore.WriteOutcome.Queued, capture(79.0))
        val second = store.recent.first { it.id != first.id }
        assertTrue(store.delete(second))
        assertEquals(listOf(MeasurementValue.Scalar(81.5)), store.recent.map { it.value })
        assertEquals("the one that was taken back is gone from the outbox", 1, world.outbox.pendingCount())

        server.answer = { Answer.data(row("row-1", "WEIGHT", 81.5)) }
        server.requests.clear()
        replay().runOnce()
        val sent = server.requests.single()
        assertEquals("POST /api/measurements", server.asked.single())
        assertTrue(sent.body?.utf8().orEmpty(), "\"value\":81.5" in sent.body?.utf8().orEmpty() && "after sport" in sent.body?.utf8().orEmpty())
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `an older server is sent both halves of a blood pressure, a newer one the whole reading`() = onMain {
        val pressure = Measurement(
            id = "sys-1", kind = MetricKind.bloodPressure, recordedAt = at, value = MeasurementValue.BloodPressure(124.0, 81.0),
            source = MeasurementSource.withings, bloodPressureDiastolicId = "dia-1",
        )
        val pulse = Measurement(id = "pulse-1", kind = MetricKind.pulse, recordedAt = at, value = MeasurementValue.Scalar(62.0), source = MeasurementSource.withings)
        server.answer = { if (it.method == "DELETE") Answer(204) else Answer.data("""{"deleted":2,"restored":3}""") }
        for ((known, asked, left) in listOf(
            Triple("1.46.1", "POST /api/measurements/bulk-delete", listOf("pulse-1")),
            Triple("1.46.2", "DELETE /api/measurements/sys-1", emptyList()),
        )) {
            val undo = UndoCoordinator()
            val store = MeasurementsStore(
                MeasurementsRepository(world.api, outbox = world.outbox), undoCoordinator = undo, serverVersionDefaults = version(known),
            )
            store.recent = listOf(pressure, pulse)
            server.requests.clear()
            assertTrue(store.delete(pressure))
            assertEquals(listOf(asked), server.asked)
            assertEquals(left, store.recent.map { it.id })
            undo.performUndo()
            assertEquals(asked, "POST /api/measurements/restore", server.asked.last())
            assertEquals(setOf("sys-1", "pulse-1"), store.recent.map { it.id }.toSet())
        }
    }

    @Test
    fun `what the server refuses comes back`() = onMain {
        val weight = Measurement(id = "row-1", kind = MetricKind.weight, recordedAt = at, value = MeasurementValue.Scalar(80.0))
        val store = MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox))
        store.recent = listOf(weight)
        server.answer = { Answer.refusal(422, "measurement.invalid") }
        assertFalse(store.update(weight, value = MeasurementValue.Scalar(8000.0), recordedAt = at, note = null))
        assertFalse(store.delete(weight))
        assertFalse(store.bulkDelete(listOf(weight)))
        assertEquals(listOf(weight), store.recent)
        assertEquals(0, world.outbox.pendingCount())
    }

    @Test
    fun `a kind nobody can enter by hand is refused by its name`() = onMain {
        val before = Localized.catalogue
        val said = mutableListOf<Any>()
        Localized.catalogue = StringCatalogue { key, arguments ->
            if (key == "measurement.error.notSerializable") said.addAll(arguments)
            key
        }
        try {
            val repo = MeasurementsRepository(world.api, outbox = world.outbox).apply { displayName = { "Name of ${it.rawValue}" } }
            val store = MeasurementsStore(repo)
            store.captureReturningOutcome(MetricKind.vascularAge, MeasurementValue.Scalar(40.0), note = null, recordedAt = at)
        } finally {
            Localized.catalogue = before
        }
        assertEquals("Name of vascularAge", said.firstOrNull())
        assertEquals(emptyList<String>(), server.asked)
        assertEquals(0, world.outbox.pendingCount())
    }

    // MARK: - Metrics of one's own

    @Test
    fun `a new name among the own metrics is told outside of the app, the same list is not`() = onMain {
        val store = CustomMetricsStore(CustomMetricsRepository(world.api, world.outbox))
        val told = mutableListOf<List<String>>()
        store.onNamesDidChange = { told += it }
        fun answer(vararg names: String) {
            server.answer = { Answer.data("""{"customMetrics":[${names.joinToString { """{"id":"$it","name":"$it","unit":"points"}""" }}]}""") }
        }
        answer("Back pain")
        store.load()
        store.load()
        answer("Back pain", "Focus")
        store.load()
        assertNull(store.lastError)
        assertEquals(listOf(listOf("Back pain"), listOf("Back pain", "Focus")), told)
    }

    // MARK: - Journals

    @Test
    fun `a dose step goes up once, and one the server removed goes`() = onMain {
        val local = GLP1LocalRepository(
            GLP1LocalStore(file = null, cipher = null), doseChangeServer = Glp1DoseChangeRepository(world.api, MedicationsRepository(world.api, world.outbox)),
        )
        val store = TitrationLadderStore("med-1", catalogDrug = null, repo = local)
        server.answer = {
            Answer.data("""{"doseChange":{"id":"dose-1","effectiveFrom":"2026-12-01T00:00:00.000Z","doseValue":5,"doseUnit":"mg"}}""")
        }
        assertNull(store.add(effectiveFrom = Instant.parse("2026-12-01T08:00:00Z"), doseMg = 5.0, note = null))
        store.settleUpload()
        store.load(store.serverChanges)
        store.settleUpload()
        assertEquals(listOf("POST /api/medications/med-1/glp1"), server.asked)
        assertEquals(listOf("dose-1"), store.mergedTimeline.map { it.id })

        server.answer = { Answer.refusal(410, "glp1.doseChange.deleted") }
        store.add(effectiveFrom = Instant.parse("2026-12-08T08:00:00Z"), doseMg = 7.5, note = null)
        store.settleUpload()
        assertEquals(listOf("dose-1"), store.localSteps.map { it.serverID })
        assertEquals(5.0, store.currentStep?.dose)
    }

    @Test
    fun `a side effect waits for the server, and one it refuses is not kept`() = onMain {
        val repo = MedicationTherapyLogRepository(world.api, world.outbox)
        val store = SideEffectsLogbookStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)), serverRepo = repo)
        server.answer = { Answer(503) }
        assertNull(store.log(loggedAt = at, entry = SideEffectKind.nausea.rawValue, severity = 3, note = " after dinner "))
        assertEquals(listOf("after dinner"), store.entries.map { it.note })
        assertEquals(1, world.outbox.pendingCount())
        server.answer = { Answer.refusal(422, "validation") }
        assertTrue(store.log(loggedAt = at, entry = SideEffectKind.headache.rawValue, severity = 3, note = null) != null)
        assertEquals(1, store.entries.size)

        server.answer = {
            Answer.data(
                """{"id":"log-1","userId":"u","medicationId":"med-1","category":"GI","entry":"NAUSEA","severity":3,"occurredAt":"2026-12-23T08:00:00Z"}""",
            )
        }
        server.requests.clear()
        replay(repo).runOnce()
        assertEquals(listOf("POST /api/medications/med-1/side-effects"), server.asked)
    }

    @Test
    fun `the journals outlive the app, a missing answer about the key, and nothing else`() = onMain {
        val file = File(folder.root, "glp1.sealed")
        suspend fun note(repo: GLP1LocalRepository) = repo.addTitrationStep("med-1", effectiveFrom = at, doseMg = 500.0, note = "  ")
        note(GLP1LocalRepository(GLP1LocalStore(file, PlainOutboxPayloads())))
        val again = GLP1LocalRepository(GLP1LocalStore(file, PlainOutboxPayloads()))
        assertEquals(listOf(100.0 to null), again.titrationSteps("med-1").map { it.doseMg to it.note })
        assertEquals(0, again.titrationSteps("med-2").size)

        val before = file.readBytes().toList()
        val locked = GLP1LocalRepository(GLP1LocalStore(file, Refusing(CipherError.KeyUnavailable("locked"))))
        assertEquals(0, locked.titrationSteps("med-1").size)
        note(locked)
        assertEquals("a run without the key leaves the file alone", before, file.readBytes().toList())

        assertEquals(0, GLP1LocalRepository(GLP1LocalStore(file, Refusing(CipherError.KeyMissing))).titrationSteps("med-1").size)
        assertFalse("what nobody can open any more goes", file.exists())
    }

    private class Refusing(private val error: CipherError) : OutboxPayloadCiphering {
        override fun encrypt(plaintext: ByteString): ByteString = plaintext
        override fun decrypt(ciphertext: ByteString): ByteString = throw error
    }

    @Test
    fun `a server that knows the step already is not asked again`() = onMain {
        val local = GLP1LocalRepository(
            GLP1LocalStore(file = null, cipher = null), doseChangeServer = Glp1DoseChangeRepository(world.api, MedicationsRepository(world.api, world.outbox)),
        )
        val step = local.addTitrationStep("med-1", effectiveFrom = at, doseMg = 5.0, note = null)
        val store = TitrationLadderStore("med-1", catalogDrug = null, repo = local)
        store.load(listOf(Glp1DoseChangeDTO(id = "dose-1", effectiveFrom = at, doseValue = 5.0, doseUnit = "mg", clientId = step.id)))
        store.settleUpload()
        assertEquals(emptyList<String>(), server.asked)
        assertEquals(listOf("dose-1"), store.localSteps.map { it.serverID })
    }
}
