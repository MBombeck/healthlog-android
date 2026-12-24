package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryPatch
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.AllergiesRepository
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.create
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.repositories.unconfirmedMarker
import dev.healthlog.android.repositories.update
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.PenInventoryStore
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What is saved without a server is saved: the page shows it, says no error and
 * is not asked for it again. Once the server is back it gets everything, in
 * order and at the addresses it knows.
 */
class WaitingWritesTests : StoreTest() {
    private val stamps = """"createdAt":"2026-11-01T08:00:00.000Z","updatedAt":"2026-11-01T08:00:00.000Z""""
    private val illness by lazy { IllnessRepository(world.api, world.outbox) }
    private val allergies by lazy { AllergiesRepository(world.api, world.outbox) }
    private val metrics by lazy { CustomMetricsRepository(world.api, outbox = world.outbox) }
    private val labs by lazy { LabsRepository(world.api, world.outbox) }
    private val measurements by lazy { MeasurementsRepository(world.api, outbox = world.outbox) }
    private val journal by lazy { MedicationTherapyLogRepository(world.api, world.outbox) }

    private fun goOffline() {
        server.answer = { Answer(503) }
    }

    private val made = AtomicInteger()

    /** Everything is taken, and what is new gets an id. */
    private fun comeBack() {
        server.requests.clear()
        server.answer = { request ->
            val path = request.url.encodedPath
            val id = if (request.method == "POST") "srv-${made.incrementAndGet()}" else path.substringAfterLast("/")
            Answer.data(
                when {
                    request.method == "DELETE" -> """{"deleted":true}"""
                    path.endsWith("/day-logs") -> """{"id":"$id","episodeId":"e","date":"2026-11-20","symptoms":[],$stamps}"""
                    path.startsWith("/api/illness") -> episode(id)
                    path.startsWith("/api/allergies") -> """{"id":"$id","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","status":"ACTIVE",$stamps}"""
                    path.startsWith("/api/biomarkers") -> """{"id":"$id","name":"Ferritin","unit":"ng/mL","hasContext":false,$stamps}"""
                    path.startsWith("/api/labs") ->
                        """{"id":"$id","analyte":"Glucose","value":5.4,"unit":"mmol/L","takenAt":"2026-07-04T08:00:00.000Z","source":"MANUAL","hasNote":false,"rangeStatus":"unknown",$stamps}"""
                    path.contains("/entries") -> """{"id":"$id","customMetricId":"m","value":3,"unit":"g","measuredAt":"2026-11-20T08:00:00.000Z",$stamps}"""
                    path.startsWith("/api/custom-metrics") -> """{"id":"$id","name":"Creatine","unit":"g",$stamps}"""
                    path.startsWith("/api/measurements") -> {
                        val body = request.body?.utf8().orEmpty()
                        val type = if ("BLOOD_PRESSURE_DIA" in body || id.endsWith("2")) "BLOOD_PRESSURE_DIA" else "BLOOD_PRESSURE_SYS"
                        """{"id":"$id","type":"$type","value":120,"unit":"mmHg","measuredAt":"2026-11-20T08:00:00.000Z","source":"MANUAL"}"""
                    }
                    else -> "{}"
                },
            )
        }
    }

    private fun episode(id: String) =
        """{"id":"$id","label":"Cold","type":"INFECTION","lifecycle":"ACUTE","onsetAt":"2026-11-18T08:00:00.000Z","resolvedAt":null,"parentConditionId":null,"note":null,$stamps}"""

    private suspend fun sendWhatWaits() {
        val replay = OutboxReplayService(
            world.outbox, MedicationsRepository(world.api, world.outbox), currentUserProvider = { world.keychain.getString(KeychainKey.userID) },
            allergiesRepo = allergies, illnessRepo = illness, attemptBackoff = 0.0, pause = {}, measurementsRepo = measurements, therapyLogRepo = journal,
            labsRepo = labs, customMetricsRepo = metrics,
        )
        replay.runOnce()
        repeat(300) { if (world.outbox.snapshot().isNotEmpty()) delay(10) }
        assertEquals("nothing is left", emptyList<OutboxKind>(), world.outbox.snapshot().map { it.kind })
        assertEquals(0, world.outbox.deadLetterCount())
    }

    private fun writes() = server.asked.filterNot { it.startsWith("GET") }

    // MARK: - Illness

    @Test
    fun `an episode saved without a server is one episode`() = onMain {
        goOffline()
        val store = IllnessStore(illness)
        val created = checkNotNull(store.createEpisode(IllnessEpisodeCreate(label = "Cold", type = IllnessType.infection)))
        assertNull(store.lastError)
        assertEquals(listOf("Cold"), store.episodes.map { it.label })
        assertEquals(listOf(OutboxKind.createIllnessEpisode), world.outbox.snapshot().map { it.kind })
        assertEquals("others can only point to what the server knows", emptyList<String>(), store.linkableEpisodes.map { it.id })

        // What is done to it meanwhile follows it, and never asks for an address the server does not have.
        server.requests.clear()
        store.select(created)
        assertTrue(store.updateEpisode(created.id, IllnessEpisodePatch(label = "Bad cold")))
        assertTrue(store.upsertDayLog(created.id, IllnessDayLogUpsert(date = "2026-11-20", functionalImpact = 2)))
        assertEquals(listOf("Bad cold"), store.episodes.map { it.label })
        assertEquals(2, store.dayLogsByDate["2026-11-20"]?.functionalImpact)
        assertEquals(emptyList<String>(), server.asked)

        comeBack()
        sendWhatWaits()
        assertEquals(listOf("POST /api/illness/episodes", "PATCH /api/illness/episodes/srv-1", "POST /api/illness/episodes/srv-1/day-logs"), writes())
    }

    @Test
    fun `a deleted episode stays deleted without a server, and can be taken back`() = onMain {
        val undo = UndoCoordinator()
        val store = IllnessStore(illness, undo)
        server.answer = { Answer.data("[${episode("a")}]") }
        store.load()
        goOffline()
        store.deleteEpisode(store.episodes.single(), undoMessage = "removed")
        assertEquals(emptyList<String>(), store.episodes.map { it.id })
        assertNull(store.lastError)
        undo.performUndo()
        assertEquals(listOf("a"), store.episodes.map { it.id })
        assertNull(store.lastError)
        comeBack()
        sendWhatWaits()
        assertEquals("in the order it was meant", listOf("DELETE /api/illness/episodes/a", "POST /api/illness/episodes/a/restore"), writes())
    }

    @Test
    fun `a change of an episode without a server is shown as it will be`() = onMain {
        val store = IllnessStore(illness)
        server.answer = { Answer.data("[${episode("a")}]") }
        store.load()
        goOffline()
        assertTrue(store.updateEpisode("a", IllnessEpisodePatch(label = "Flu", note = "Fever")))
        assertTrue(store.resolveEpisode("a", resolvedAt = "2026-11-24T08:00:00Z"))
        assertNull(store.lastError)
        assertEquals("Flu" to "Fever", store.episodes.single().let { it.label to it.note })
        assertEquals("2026-11-24T08:00:00Z", store.episodes.single().resolvedAt)
    }

    // MARK: - Records the server does not know yet

    @Test
    fun `a change of an allergy that waits follows it to its address`() = onMain {
        goOffline()
        val store = AllergiesStore(allergies)
        val created = checkNotNull(store.create(AllergyCreate(substance = "Penicillin")))
        server.requests.clear()
        assertTrue(store.update(created.id, AllergyPatch(note = RecordPatchField.Set("Rash"))))
        assertEquals("nobody is asked for an id of this phone", emptyList<String>(), server.asked)
        comeBack()
        sendWhatWaits()
        assertEquals(listOf("POST /api/allergies", "PATCH /api/allergies/srv-1"), writes())
    }

    @Test
    fun `a lab value and a marker keep what was changed while they waited`() = onMain {
        goOffline()
        val store = LabsStore(labs)
        assertTrue(store.createLab(LabResultCreate(analyte = "Glucose", value = 5.4, unit = "mmol/L", takenAt = "2026-07-04T08:00:00.000Z")))
        assertTrue(store.createBiomarker(BiomarkerCreate(name = "Ferritin", unit = "ng/mL")))
        assertTrue(store.updateLab(store.labs.single().id, LabResultPatch(value = 5.6)))
        assertNull(store.lastError)
        assertEquals(5.6, store.labs.single().value ?: 0.0, 0.0)
        assertTrue(store.updateBiomarker(store.biomarkers.single().id, BiomarkerPatch(unit = "µg/L")))
        comeBack()
        sendWhatWaits()
        assertEquals(listOf("POST /api/labs", "POST /api/biomarkers", "PUT /api/labs/srv-1", "PUT /api/biomarkers/srv-2"), writes().map { it.replace("PATCH", "PUT") })
    }

    @Test
    fun `a metric, its value and the correction of it find each other`() = onMain {
        goOffline()
        val store = CustomMetricsStore(metrics)
        assertTrue(store.createMetric(CustomMetricCreate(name = "Creatine", unit = "g")))
        val metric = store.metrics.single().id
        assertTrue(store.createEntry(metric, CustomMetricEntryCreate(value = 3.0, measuredAt = "2026-11-20T08:00:00.000Z")))
        assertTrue(store.updateEntry(metric, store.entries(`for` = metric).single().id, CustomMetricEntryPatch(value = 5.0)))
        assertNull(store.lastError)
        assertEquals(listOf(5.0), store.entries(`for` = metric).map { it.value })
        comeBack()
        sendWhatWaits()
        assertEquals(listOf("POST /api/custom-metrics", "POST /api/custom-metrics/srv-1/entries", "PATCH /api/custom-metrics/srv-1/entries/srv-2"), writes())
    }

    /** iOS 1.7 puts the id of the value in the place of the metric when it sends them later. */
    @Test
    fun `a value of a stored metric is changed and deleted at its own address`() = onMain {
        goOffline()
        val store = CustomMetricsStore(metrics)
        assertTrue(store.updateEntry("metric-1", "entry-1", CustomMetricEntryPatch(value = 5.0)))
        assertTrue(store.deleteEntry("metric-1", "entry-2"))
        assertNull(store.lastError)
        comeBack()
        sendWhatWaits()
        assertEquals(listOf("PATCH /api/custom-metrics/metric-1/entries/entry-1", "DELETE /api/custom-metrics/metric-1/entries/entry-2"), writes())
    }

    // MARK: - Readings

    /** The upper value and the lower one are two rows on the server. iOS 1.7 corrects the upper one alone. */
    @Test
    fun `a blood pressure corrected on its way is corrected in both values`() = onMain {
        val local = Measurement(id = "local-1", kind = MetricKind.bloodPressure, recordedAt = HLClock.now(), value = MeasurementValue.BloodPressure(systolic = 142.0, diastolic = 91.0))
        goOffline()
        runCatching { measurements.create(local) }
        // It was on its way once, so it is not rewritten: the correction waits behind it.
        world.outbox.snapshot().single().let { world.outbox.touchAttempt(it.id, lastError = OutboxReplayService.unconfirmedMarker(it, HLClock.now())) }
        runCatching { measurements.update("local-1", MeasurementPatch.of(value = 132.0, diastolic = 81.0), MetricKind.bloodPressure) }
        assertEquals(listOf(OutboxKind.createMeasurement, OutboxKind.updateMeasurement), world.outbox.snapshot().map { it.kind })
        comeBack()
        sendWhatWaits()
        assertEquals(
            listOf("POST /api/measurements", "POST /api/measurements", "PUT /api/measurements/srv-1", "PUT /api/measurements/srv-2"), writes(),
        )
        assertTrue("81" in server.requests.last().body?.utf8().orEmpty())
    }

    // MARK: - Pens

    @Test
    fun `a pen entered without a server is one pen, and the server learns that it was opened`() = onMain {
        val store = PenInventoryStore("med-1", GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)), journal)
        val bought = Instant.parse("2026-11-20T08:00:00Z")
        goOffline()
        assertNull(store.add(manufacturer = "Mounjaro", doseStrength = "5 mg", dispensedAt = bought, firstUsedAt = bought.plusSeconds(3600), notes = null))
        val row = """{"id":"box-1","medicationId":"med-1","manufacturer":"Mounjaro","doseStrength":"5 mg","containerType":"PEN","state":"ACTIVE","unitsTotal":4,"unitsRemaining":4,"purchasedAt":"2026-11-20T08:00:00.000Z",$stamps}"""
        server.answer = { Answer.data(if (it.method == "GET") """{"items":[$row],"meta":{"total":1}}""" else row) }
        server.requests.clear()
        store.load()
        assertEquals(1, store.pens.size)
        assertEquals("box-1", store.pens.single().serverID)
        assertNotNull("what the phone knows of it stays", store.activePen)
        assertEquals(1, server.asked.count { it.startsWith("PATCH") || it.startsWith("PUT") })
        store.load()
        assertEquals("not a second one the next time", 1, store.pens.size)
    }
}
