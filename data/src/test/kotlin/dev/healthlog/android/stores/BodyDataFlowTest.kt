package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.DocumentsRepository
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
import dev.healthlog.android.repositories.WorkoutsRepository
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.SideEffectKind
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore
import dev.healthlog.android.screens.glp1.TitrationLadderStore
import dev.healthlog.android.services.DocumentUploads
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Writing without a network, taking a delete back, and what outlives the end of the app. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BodyDataFlowTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val world by lazy { World(server) }
    private val at: Instant = Instant.parse("2026-12-23T08:00:00Z")

    @Before
    fun useMain() = Dispatchers.setMain(main)

    @After
    fun releaseMain() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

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
        assertEquals(5.0, store.currentStep?.doseMg)
    }

    @Test
    fun `a side effect waits for the server, and one it refuses is not kept`() = onMain {
        val repo = MedicationTherapyLogRepository(world.api, world.outbox)
        val store = SideEffectsLogbookStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)), serverRepo = repo)
        server.answer = { Answer(503) }
        assertNull(store.log(loggedAt = at, kind = SideEffectKind.nausea, severity = 3, note = " after dinner "))
        assertEquals(listOf("after dinner"), store.entries.map { it.note })
        assertEquals(1, world.outbox.pendingCount())
        server.answer = { Answer.refusal(422, "validation") }
        assertTrue(store.log(loggedAt = at, kind = SideEffectKind.headache, severity = 3, note = null) != null)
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

    // MARK: - Workouts

    @Test
    fun `the list goes on page by page and forgets what was deleted meanwhile`() = onMain {
        var all = (1..5).map { """{"id":"w$it","startedAt":"2026-12-${20 - it}T07:00:00Z","source":"APPLE_HEALTH"}""" }
        server.answer = { request ->
            val offset = checkNotNull(request.url.queryParameter("offset")).toInt()
            val rows = all.drop(offset).take(2).joinToString(",")
            Answer.data("""{"workouts":[$rows],"meta":{"total":${all.size},"limit":2,"offset":$offset,"droppedDuplicates":0}}""")
        }
        val store = WorkoutsStore(WorkoutsRepository(world.api, cacheTTL = 0.0))
        store.load(limit = 2)
        store.loadNextPage()
        assertEquals(listOf("w1", "w2", "w3", "w4"), store.workouts.map { it.id })
        all = all.filterNot { "\"w1\"" in it }
        while (store.hasMorePages) store.loadNextPage()
        assertEquals(listOf("w2", "w3", "w4", "w5"), store.workouts.map { it.id })
        assertNull(store.loadMoreError)
    }

    // MARK: - Documents

    private val stored = """{"data":{"id":"doc-1","kind":"OTHER","mimeType":"application/pdf","byteSize":3,"status":"STORED"},"error":null}"""

    private fun uploads(owner: () -> String?) =
        DocumentUploads(DocumentsRepository(world.api), directory = File(folder.root, "uploads"), cipher = PlainOutboxPayloads(), currentOwner = owner)

    @Test
    fun `an upload that broke off with the app is sent again under its own key`() = onMain {
        server.answer = { Answer(201, stored) }
        val draft = DocumentUploadDraft("PDF".encodeUtf8(), filename = "scan.pdf", mimeType = "application/pdf", title = "Letter")
        var key: String? = null
        var scheduled = 0
        val first = uploads { "hermetic-user" }.apply { schedule = { scheduled += 1 } }
        val under = CompletableDeferred<Unit>()
        // The process ends while the request is out: nobody cleans up.
        val upload = launch(start = CoroutineStart.UNDISPATCHED) {
            first.keeping(draft) {
                key = it.raw
                under.complete(Unit)
                File(folder.root, "uploads").copyRecursively(File(folder.root, "survivors"))
                CompletableDeferred<Unit>().await()
            }
        }
        under.await()
        upload.cancelAndJoin()
        assertEquals(1, scheduled)
        File(folder.root, "survivors").copyRecursively(File(folder.root, "uploads"), overwrite = true)

        assertTrue("another account leaves it alone, and nothing is left to do for this one", uploads { "someone-else" }.resume())
        assertEquals(emptyList<String>(), server.asked)
        world.keychain.setString("hermetic-user", KeychainKey.userID)
        assertTrue(uploads { "hermetic-user" }.resume())
        val sent = server.requests.single()
        assertEquals(key, sent.headers["Idempotency-Key"])
        assertTrue(sent.body?.utf8().orEmpty().contains("filename=\"scan.pdf\""))
        assertEquals(0, File(folder.root, "uploads").list().orEmpty().size)
        assertTrue(uploads { "hermetic-user" }.resume())
        assertEquals(1, server.requests.size)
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
