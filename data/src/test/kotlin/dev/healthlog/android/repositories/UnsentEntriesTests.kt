package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementPatch
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.custommetrics.CustomMetricCreate
import dev.healthlog.android.models.custommetrics.CustomMetricEntryCreate
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.records.FamilyRelationship
import dev.healthlog.android.repositories.UnsentRecord.Change
import dev.healthlog.android.repositories.UnsentRecord.Subject
import dev.healthlog.android.repositories.UnsentRecord.Value
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Whoever entered something sees what is missing on the server, and decides what becomes of each entry. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnsentEntriesTests {
    @get:Rule
    val server = TestServer()

    private val start: Instant = Instant.parse("2026-12-22T08:00:00Z")
    private var clock = start
    private lateinit var world: World
    private lateinit var replay: OutboxReplayService
    private val outbox get() = world.outbox

    private val spent = "500"
    private val refused = "Server(status=422, code=labs.invalid, message=no)"
    private val unanswered = "${OutboxReplayService.unconfirmedPrefix}${start.epochSecond}"

    /** What the server holds of the medication, for the question before a dose goes out. */
    private var history = ""

    @Before
    fun prepare() {
        HLClock.hold(start, ZoneId.of("Europe/Berlin"))
        world = World(server)
        val knowing = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) }
        replay = OutboxReplayService(
            outbox = outbox, medicationsRepo = MedicationsRepository(world.api, outbox, capabilityDefaults = knowing), currentUserProvider = { "hermetic-user" },
            clock = { clock }, pause = {}, measurementsRepo = MeasurementsRepository(world.api, outbox = outbox), labsRepo = LabsRepository(world.api, outbox),
        )
        server.answer = { request ->
            val path = request.url.encodedPath
            when {
                request.method == "GET" && path.endsWith("/dose-history") -> Answer.data("""{"from":"2026-12-22T00:00:00Z","to":"2026-12-23T00:00:00Z","rows":[$history]}""")
                request.method == "GET" -> Answer.data("""{"events":[],"meta":{"total":0,"limit":50,"offset":0,"hasMore":false}}""")
                path == "/api/medications/intake/bulk" -> Answer.data("""{"entries":[{"index":0,"status":"inserted","id":"i-1"}]}""")
                path == "/api/biomarkers" -> Answer.data("""{"id":"bio-1","name":"Ferritin","unit":"ng/mL"}""")
                path == "/api/labs" -> Answer.data("""{"id":"lab-1","analyte":"Ferritin","value":99,"unit":"ng/mL","takenAt":"2026-12-22T12:00:00Z"}""")
                else -> Answer.data("""{"id":"srv-1","type":"WEIGHT","value":72.0,"measuredAt":"2026-12-22T08:00:00Z"}""")
            }
        }
    }

    @After
    fun letGo() = HLClock.release()

    /** A row the replay gave up: refused, or its first send without an answer for days. */
    private suspend fun setAside(
        kind: OutboxKind, payload: ByteString, note: String? = refused, key: String = UUID.randomUUID().toString(), minute: Long = 0, clientEntityId: String? = null,
    ): UUID = OutboxQueue.Operation(kind = kind, payload = payload, idempotencyKey = key, createdAt = start.plusSeconds(minute * 60), clientEntityId = clientEntityId)
        .also {
            outbox.enqueue(it)
            outbox.markDeadLetter(it.id, lastError = note)
        }.id

    private inline fun <reified T> T.stored(): ByteString = OutboxQueue.Payloads.encode(this)

    private fun reading(id: String = "local-1", value: Double = 82.0) = Measurement(id, MetricKind.weight, start, MeasurementValue.Scalar(value))

    private fun take(key: String, at: Instant = start, slot: Instant? = start, skipped: Boolean = false) = OutboxQueue.Payloads.ReminderIntake(
        MedicationsRepository.BulkIntakeEntry("med-1", scheduledFor = slot, takenAt = at.takeIf { !skipped }, skipped = skipped, idempotencyKey = key),
    )

    private suspend fun entries() = outbox.unsentEntries()

    // MARK: - What each kind says

    private class Said(val kind: OutboxKind, val payload: String, val expected: UnsentRecord)

    private val day: Instant = Instant.parse("2026-12-20T11:00:00Z")
    private val draw: Instant = Instant.parse("2026-12-20T07:30:00Z")

    private val said = listOf(
        Said(
            OutboxKind.takeMedication, """{"entry":{"medicationId":"med-1","scheduledFor":"2026-12-20T07:30:00Z","takenAt":"2026-12-20T09:00:00Z","skipped":false}}""",
            UnsentRecord(Subject.dose, Change.entered, reference = "med-1", value = Value.Dose(skipped = false), at = draw),
        ),
        Said(
            OutboxKind.logMedicationIntake, """{"medicationId":"med-1","body":{"scheduledFor":"2026-12-20T07:30:00Z","skipped":true}}""",
            UnsentRecord(Subject.dose, Change.entered, reference = "med-1", value = Value.Dose(skipped = true), at = draw),
        ),
        Said(
            OutboxKind.updateIntake, """{"medicationId":"med-1","eventId":"e-1","patch":{},"seen":{"scheduledFor":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.dose, Change.corrected, reference = "med-1", at = draw),
        ),
        Said(
            OutboxKind.deleteIntake, """{"medicationId":"med-1","eventId":"e-1","seen":{"scheduledFor":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.dose, Change.takenBack, reference = "med-1", at = draw),
        ),
        Said(
            OutboxKind.undoUnansweredIntake, """{"medicationId":"med-1","writeKey":"k","slotAt":"2026-12-20T07:30:00Z"}""",
            UnsentRecord(Subject.dose, Change.takenBack, reference = "med-1", at = draw),
        ),
        Said(OutboxKind.deleteMeasurement, """{"id":"m-1"}""", UnsentRecord(Subject.reading, Change.removed, reference = "m-1")),
        Said(OutboxKind.bulkDeleteMeasurements, """{"ids":["a","b","c"]}""", UnsentRecord(Subject.reading, Change.removed, value = Value.Count(3))),
        Said(OutboxKind.deleteMood, """{"id":"mood-1"}""", UnsentRecord(Subject.mood, Change.removed, reference = "mood-1")),
        Said(OutboxKind.createMedication, """{"body":{"name":"Ramipril","dose":"5 mg"}}""", UnsentRecord(Subject.medication, Change.entered, name = "Ramipril", value = Value.Words("5 mg"))),
        Said(OutboxKind.updateMedication, """{"id":"med-1","patch":{"dose":"10 mg"}}""", UnsentRecord(Subject.medication, Change.corrected, reference = "med-1", value = Value.Words("10 mg"))),
        Said(OutboxKind.deleteMedication, """{"id":"med-1"}""", UnsentRecord(Subject.medication, Change.removed, reference = "med-1")),
        Said(
            OutboxKind.createMedicationSideEffect, """{"medicationId":"med-1","body":{"entry":"NAUSEA","severity":2,"occurredAt":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.medication, Change.entered, reference = "med-1", value = Value.SideEffect("NAUSEA"), at = draw),
        ),
        Said(
            OutboxKind.deleteMedicationSideEffect, """{"medicationId":"med-1","logId":"l-1"}""",
            UnsentRecord(Subject.medication, Change.removed, reference = "med-1", value = Value.SideEffect(null)),
        ),
        Said(
            OutboxKind.createMedicationInventory, """{"medicationId":"med-1","body":{"unitsTotal":30}}""",
            UnsentRecord(Subject.medication, Change.entered, reference = "med-1", value = Value.Supply(30.0)),
        ),
        Said(
            OutboxKind.updateMedicationInventory, """{"medicationId":"med-1","itemId":"i-1","patch":{"unitsRemaining":12}}""",
            UnsentRecord(Subject.medication, Change.corrected, reference = "med-1", value = Value.Supply(12.0)),
        ),
        Said(
            OutboxKind.deleteMedicationInventory, """{"medicationId":"med-1","itemId":"i-1"}""",
            UnsentRecord(Subject.medication, Change.removed, reference = "med-1", value = Value.Supply(null)),
        ),
        // The day holds more than the bleeding, and the list says nothing of it.
        Said(
            OutboxKind.logCycleDayLog, """{"write":{"date":"2026-12-20","flow":"HEAVY","sexualActivity":true,"pregnancyTest":"POSITIVE","note":"private","loggedAt":"2026-12-20T07:30:00Z","source":"MANUAL"}}""",
            UnsentRecord(Subject.cycleDay, Change.entered, value = Value.Flow(CycleFlowLevel.heavy), at = day, isDay = true),
        ),
        Said(OutboxKind.updateCycleDayLog, """{"id":"d-1","patch":{"note":"private"}}""", UnsentRecord(Subject.cycleDay, Change.corrected, reference = "d-1")),
        Said(OutboxKind.deleteCycleDayLog, """{"id":"d-1"}""", UnsentRecord(Subject.cycleDay, Change.removed, reference = "d-1")),
        Said(
            OutboxKind.cyclePeriod, """{"request":{"action":"start","date":"2026-12-20","loggedAt":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.period, Change.entered, value = Value.Period(begins = true), at = day, isDay = true),
        ),
        Said(
            OutboxKind.createLab, """{"body":{"biomarkerId":"bio-1","value":99,"unit":"ng/mL","takenAt":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.lab, Change.entered, reference = "bio-1", value = Value.Number(99.0, "ng/mL"), at = draw),
        ),
        Said(OutboxKind.updateLab, """{"id":"lab-1","patch":{"value":98}}""", UnsentRecord(Subject.lab, Change.corrected, reference = "lab-1", value = Value.Number(98.0, null))),
        Said(OutboxKind.deleteLab, """{"id":"lab-1"}""", UnsentRecord(Subject.lab, Change.removed, reference = "lab-1")),
        Said(OutboxKind.restoreLabs, """{"ids":["lab-1","lab-2"]}""", UnsentRecord(Subject.lab, Change.restored, value = Value.Count(2))),
        Said(OutboxKind.createBiomarker, """{"body":{"name":"Ferritin","unit":"ng/mL"}}""", UnsentRecord(Subject.marker, Change.entered, name = "Ferritin", value = Value.Words("ng/mL"))),
        Said(OutboxKind.updateBiomarker, """{"id":"bio-1","patch":{"name":"Ferritin"}}""", UnsentRecord(Subject.marker, Change.corrected, name = "Ferritin", reference = "bio-1")),
        Said(OutboxKind.deleteBiomarker, """{"id":"bio-1"}""", UnsentRecord(Subject.marker, Change.removed, reference = "bio-1")),
        Said(
            OutboxKind.createIllnessEpisode, """{"body":{"label":"Cold","type":"INFECTION","onsetAt":"2026-12-20"}}""",
            UnsentRecord(Subject.illness, Change.entered, name = "Cold", value = Value.Illness(IllnessType.infection), at = day, isDay = true),
        ),
        Said(OutboxKind.updateIllnessEpisode, """{"id":"ill-1","patch":{"label":"Flu"}}""", UnsentRecord(Subject.illness, Change.corrected, name = "Flu", reference = "ill-1")),
        Said(OutboxKind.deleteIllnessEpisode, """{"id":"ill-1"}""", UnsentRecord(Subject.illness, Change.removed, reference = "ill-1")),
        Said(OutboxKind.restoreIllnessEpisode, """{"id":"ill-1"}""", UnsentRecord(Subject.illness, Change.restored, reference = "ill-1")),
        Said(
            OutboxKind.resolveIllnessEpisode, """{"id":"ill-1","resolvedAt":"2026-12-20T07:30:00Z"}""",
            UnsentRecord(Subject.illness, Change.corrected, reference = "ill-1", at = draw),
        ),
        Said(
            OutboxKind.upsertIllnessDayLog, """{"episodeId":"ill-1","body":{"date":"2026-12-20","symptoms":[],"note":"stayed in bed"}}""",
            UnsentRecord(Subject.illness, Change.entered, reference = "ill-1", value = Value.Words("stayed in bed"), at = day, isDay = true),
        ),
        Said(
            OutboxKind.createSymptomEvent, """{"body":{"definitionId":"sym-1","occurredAt":"2026-12-20T07:30:00Z","intensity":4}}""",
            UnsentRecord(Subject.symptom, Change.entered, reference = "sym-1", value = Value.Intensity(4), at = draw),
        ),
        Said(OutboxKind.createAllergy, """{"body":{"substance":"Birch","reaction":"rash"}}""", UnsentRecord(Subject.allergy, Change.entered, name = "Birch", value = Value.Words("rash"))),
        Said(OutboxKind.updateAllergy, """{"id":"a-1","patch":{"substance":"Hazel"}}""", UnsentRecord(Subject.allergy, Change.corrected, name = "Hazel", reference = "a-1")),
        Said(OutboxKind.deleteAllergy, """{"id":"a-1"}""", UnsentRecord(Subject.allergy, Change.removed, reference = "a-1")),
        Said(
            OutboxKind.createFamilyHistory, """{"body":{"relationship":"MOTHER","condition":"Diabetes"}}""",
            UnsentRecord(Subject.familyHistory, Change.entered, name = "Diabetes", value = Value.Relationship(FamilyRelationship.mother)),
        ),
        Said(OutboxKind.updateFamilyHistory, """{"id":"f-1","patch":{"condition":"Asthma"}}""", UnsentRecord(Subject.familyHistory, Change.corrected, name = "Asthma", reference = "f-1")),
        Said(OutboxKind.deleteFamilyHistory, """{"id":"f-1"}""", UnsentRecord(Subject.familyHistory, Change.removed, reference = "f-1")),
        // Neither the answers nor their sum.
        Said(OutboxKind.createMentalHealthAssessment, """{"body":{"instrument":"PHQ9","items":[3,3,3,3,3,3,3,3,3]}}""", UnsentRecord(Subject.questionnaire, Change.entered, name = "phq9")),
        Said(OutboxKind.createCustomMetric, """{"body":{"name":"Grip","unit":"kg"}}""", UnsentRecord(Subject.customMetric, Change.entered, name = "Grip", value = Value.Words("kg"))),
        Said(OutboxKind.updateCustomMetric, """{"id":"c-1","patch":{"unit":"N"}}""", UnsentRecord(Subject.customMetric, Change.corrected, reference = "c-1", value = Value.Words("N"))),
        Said(OutboxKind.deleteCustomMetric, """{"id":"c-1"}""", UnsentRecord(Subject.customMetric, Change.removed, reference = "c-1")),
        Said(
            OutboxKind.createCustomMetricEntry, """{"metricID":"c-1","entryID":"optimistic-9","body":{"value":41,"measuredAt":"2026-12-20T07:30:00Z"}}""",
            UnsentRecord(Subject.customMetric, Change.entered, reference = "c-1", value = Value.Number(41.0, null), at = draw),
        ),
        Said(
            OutboxKind.updateCustomMetricEntry, """{"metricID":"c-1","entryID":"v-1","patch":{"value":42}}""",
            UnsentRecord(Subject.customMetric, Change.corrected, reference = "c-1", value = Value.Number(42.0, null)),
        ),
        Said(OutboxKind.deleteCustomMetricEntry, """{"metricID":"c-1","entryID":"v-1"}""", UnsentRecord(Subject.customMetric, Change.removed, reference = "c-1")),
        Said(
            OutboxKind.logNutrientWater, """{"body":{"amountMl":250,"mode":"add","day":"2026-12-20"}}""",
            UnsentRecord(Subject.water, Change.entered, value = Value.Number(250.0, "ml"), at = day, isDay = true),
        ),
        Said(OutboxKind.addVisitQuestion, """{"visitId":"v-1","text":"How long?"}""", UnsentRecord(Subject.visitQuestion, Change.entered, name = "How long?", reference = "v-1")),
        Said(OutboxKind.tickVisitQuestion, """{"visitId":"v-1","questionId":"q-1","done":true}""", UnsentRecord(Subject.visitQuestion, Change.corrected, reference = "q-1")),
        Said(OutboxKind.coachAboutMeAdopt, """{"write":{"answer":"I work at night"}}""", UnsentRecord(Subject.aboutMe, Change.entered, value = Value.Words("I work at night"))),
        Said(OutboxKind.updateThresholds, """{"patch":{}}""", UnsentRecord(Subject.targets, Change.corrected)),
    )

    /** These say theirs through the types of the app, see the tests below. */
    private val saidElsewhere = setOf(OutboxKind.createMeasurement, OutboxKind.updateMeasurement, OutboxKind.logMood, OutboxKind.updateMood)

    @Test
    fun `every kind says what it holds, or why it is not listed`() {
        assertEquals(said.map { it.kind to it.expected }.joinToString("\n"), said.map { it.kind to OutboxQueue.Operation(kind = it.kind, payload = it.payload.encodeUtf8()).unsentRecord }.joinToString("\n"))
        val covered = said.map { it.kind }.toSet() + saidElsewhere
        for (kind in OutboxKind.entries) {
            assertEquals("${kind.rawValue} is either listed or says why not", kind.notListedBecause == null, kind in covered)
            val unreadable = OutboxQueue.Operation(kind = kind, payload = "no json".encodeUtf8()).unsentRecord
            if (kind.isListedWhenUnsent) assertNotNull("${kind.rawValue} is named even when it cannot be read", unreadable) else assertNull(kind.rawValue, unreadable)
        }
    }

    // MARK: - Which are listed

    @Test
    fun `only what nothing sends is listed, the latest first`() = runBlocking {
        outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.createMeasurement, payload = reading("local-9").stored(), createdAt = start))
        assertEquals("one that waits for a connection", emptyList<UnsentEntry>(), entries())
        setAside(OutboxKind.createMeasurement, reading().stored(), note = unanswered)
        setAside(OutboxKind.createLab, LabsOutboxPayloads.CreateLab(LabResultCreate(analyte = "Ferritin", value = 99.0, unit = "ng/mL", takenAt = "2026-12-23T08:00:00Z")).stored())
        setAside(OutboxKind.updateInsightsLayout, "{}".encodeUtf8())
        outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteAllergy, payload = """{"id":"a-1"}""".encodeUtf8(), createdAt = start.minusSeconds(60), attempts = 12, lastError = spent))
        assertEquals(listOf(Subject.lab, Subject.reading, Subject.allergy), entries().map { it.record.subject })
        assertEquals(listOf(OutboxHoldReason.ServerRefused(422), OutboxHoldReason.UnconfirmedTooLong, OutboxHoldReason.RetryBudgetExhausted), entries().map { it.reason })
        assertEquals("without a time of its own it is when it was written", start.minusSeconds(60), entries().last().record.at)
    }

    @Test
    fun `a correction stands in its entry, and a deleted one is gone`() = runBlocking {
        setAside(OutboxKind.createMeasurement, reading().stored(), note = unanswered, clientEntityId = "local-1")
        setAside(
            OutboxKind.updateMeasurement, MeasurementOutboxPayloads.UpdateMeasurement("local-1", MeasurementPatch.of(value = 72.0), MetricKind.weight).stored(),
            note = unanswered, minute = 1, clientEntityId = "local-1",
        )
        val only = entries().single()
        assertEquals(Change.entered, only.record.change)
        assertEquals(MeasurementValue.Scalar(72.0), (only.record.value as Value.Reading).reading.value)
        setAside(OutboxKind.deleteMeasurement, MeasurementOutboxPayloads.DeleteMeasurement("local-1").stored(), note = unanswered, minute = 2, clientEntityId = "local-1")
        assertEquals(emptyList<UnsentEntry>(), entries())
    }

    @Test
    fun `a corrected reading the server has is a correction with the new value`() = runBlocking {
        setAside(OutboxKind.updateMeasurement, MeasurementOutboxPayloads.UpdateMeasurement("m-1", MeasurementPatch.of(value = 72.0), MetricKind.weight).stored())
        val record = entries().single().record
        assertEquals(Change.corrected to MetricKind.weight, record.change to record.metric)
        assertEquals(MeasurementValue.Scalar(72.0), (record.value as Value.Reading).reading.value)
    }

    // MARK: - Sending again

    private suspend fun markerAndValue(): Pair<UUID, UUID> {
        val marker = setAside(OutboxKind.createBiomarker, LabsOutboxPayloads.CreateBiomarker(BiomarkerCreate("Ferritin", "ng/mL")).stored(), clientEntityId = "optimistic-M")
        val value = setAside(
            OutboxKind.createLab, LabsOutboxPayloads.CreateLab(LabResultCreate(biomarkerId = "optimistic-M", value = 99.0, takenAt = "2026-12-22T08:00:00Z")).stored(),
            minute = 1, clientEntityId = "optimistic-L",
        )
        return marker to value
    }

    @Test
    fun `a value of a marker made offline has its name and takes it along`() = runBlocking {
        val (_, value) = markerAndValue()
        val lab = entries().single { it.record.subject == Subject.lab }.record
        assertEquals("Ferritin" to Value.Number(99.0, "ng/mL"), lab.name to lab.value)
        replay.resendUnsent(listOf(value))
        assertEquals(listOf("POST /api/biomarkers", "POST /api/labs"), server.asked)
        assertTrue("with the id of the server", "\"bio-1\"" in server.requests.last().body!!.utf8())
        assertEquals(0, outbox.pendingCount() + outbox.deadLetterCount())
    }

    /** Under the old one the server repeats its refusal for a day without looking. */
    @Test
    fun `only after a clear refusal the entry goes out under a new key`() = runBlocking {
        val cases = mapOf(
            refused to true, "Server(status=409, code=measurement.duplicate_timestamp, message=x)" to true,
            "Server(status=409, code=idempotency.pending, message=x)" to false, unanswered to false,
        )
        for ((note, isNew) in cases) {
            server.requests.clear()
            val id = setAside(OutboxKind.createMeasurement, reading().stored(), note = note, key = "key-1", clientEntityId = "local-1")
            replay.resendUnsent(listOf(id))
            val sent = server.requests.single { it.method == "POST" }.headers["Idempotency-Key"]
            if (isNew) assertNotEquals(note, "key-1", sent) else assertEquals(note, "key-1", sent)
        }
    }

    @Test
    fun `what the server refuses again stands on the list again`() = runBlocking {
        val id = setAside(OutboxKind.createMeasurement, reading().stored(), clientEntityId = "local-1")
        server.answer = { Answer.refusal(422, "measurement.invalid") }
        replay.resendUnsent(listOf(id))
        assertEquals(listOf(id to OutboxHoldReason.ServerRefused(422)), entries().map { it.id to it.reason })
    }

    // MARK: - Doses

    private fun sentDoses() = server.requests.filter { it.method == "POST" }.map { Json.parseToJsonElement(it.body!!.utf8()).jsonObject }

    private fun keyInBody(index: Int) = sentDoses()[index]["entries"]!!.jsonArray.single().jsonObject["idempotencyKey"]?.jsonPrimitive?.content

    @Test
    fun `a refused dose asks first and keeps one key for the send and the dose`() = runBlocking {
        val id = setAside(OutboxKind.takeMedication, take("k-1").stored(), key = "k-1")
        replay.resendUnsent(listOf(id))
        assertEquals(listOf("GET /api/medications/med-1/intake", "GET /api/medications/med-1/dose-history", "POST /api/medications/intake/bulk"), server.asked)
        val header = server.requests.last().headers["Idempotency-Key"]
        assertNotEquals("k-1", header)
        assertEquals(header, keyInBody(0))
        assertTrue("the server sees nothing of the outbox", "resent" !in server.requests.last().body!!.utf8())
    }

    @Test
    fun `a dose with another take near it goes out only when the person says so`() = runBlocking {
        history = """{"kind":"ad_hoc","at":"2026-12-22T09:00:00Z","status":"ad_hoc","intake":{"id":"e-2","scheduledFor":"2026-12-22T09:00:00Z","takenAt":"2026-12-22T09:00:00Z","skipped":false}}"""
        val id = setAside(OutboxKind.takeMedication, take("k-1").stored(), note = unanswered, key = "k-1")
        replay.resendUnsent(listOf(id))
        assertEquals("not sent", 0, sentDoses().size)
        assertEquals(listOf(OutboxHoldReason.TakenSince), entries().map { it.reason })
        clock = start.plusSeconds(60)
        replay.resendUnsent(listOf(id), isConfirmed = true)
        assertEquals(1, sentDoses().size)
        assertEquals("it may have landed the first time", "k-1", server.requests.last().headers["Idempotency-Key"])
        assertEquals(emptyList<UnsentEntry>(), entries())
    }

    private fun slotRow(at: String, intake: String) = """{"kind":"slot","at":"$at","status":"upcoming","intake":$intake}"""
    private val filedAtTen = slotRow("2026-12-22T10:00:00Z", """{"id":"e-2","scheduledFor":"2026-12-22T10:00:00Z","takenAt":"2026-12-22T10:00:00Z","skipped":false}""")

    /** A plan that counts from the last dose: the server may file the take at the time it was taken, and no row has the slot any more. */
    @Test
    fun `a dose the server filed at the time it was taken is a question`() = runBlocking {
        history = filedAtTen
        val id = setAside(OutboxKind.takeMedication, take("k-1", at = start.plusSeconds(300), slot = start).stored(), note = unanswered, key = "k-1")
        replay.resendUnsent(listOf(id))
        assertEquals("not sent", 0, sentDoses().size)
        assertEquals(listOf(OutboxHoldReason.TakenSince), entries().map { it.reason })
    }

    /** The form takes the planned time as it stands, a tap never meets it. */
    @Test
    fun `a dose entered for its very time is a planned one`() = runBlocking {
        history = filedAtTen
        val id = setAside(OutboxKind.takeMedication, take("k-1", at = start, slot = start).stored(), note = unanswered, key = "k-1")
        replay.resendUnsent(listOf(id))
        assertEquals("not sent", 0, sentDoses().size)
        assertEquals(listOf(OutboxHoldReason.TakenSince), entries().map { it.reason })
    }

    @Test
    fun `the dose of another slot is no question while its own is open`() = runBlocking {
        history = slotRow("2026-12-22T08:00:00Z", "null") + "," + filedAtTen
        val id = setAside(OutboxKind.takeMedication, take("k-1", at = start.plusSeconds(300), slot = start).stored(), note = unanswered, key = "k-1")
        replay.resendUnsent(listOf(id))
        assertEquals(1, sentDoses().size)
        assertEquals(emptyList<UnsentEntry>(), entries())
    }

    /** Days late, the other take lies as far from the slot as this one. */
    @Test
    fun `a dose that was taken days late is looked for around the time it was taken`() = runBlocking {
        val id = setAside(OutboxKind.takeMedication, take("k-1", at = start.plusSeconds(3 * 86_400), slot = start).stored(), note = unanswered, key = "k-1")
        replay.resendUnsent(listOf(id))
        val asked = server.requests.single { it.url.encodedPath.endsWith("/dose-history") }.url
        assertTrue(Instant.parse(checkNotNull(asked.queryParameter("from"))) <= start.minusSeconds(86_400))
        assertTrue(Instant.parse(checkNotNull(asked.queryParameter("to"))) >= start.plusSeconds(4 * 86_400))
    }

    /** Both waited, and the first one is on the server by the time the second asks. */
    @Test
    fun `two doses that waited side by side are no question for one another`() = runBlocking {
        val first = setAside(OutboxKind.takeMedication, take("k-1", at = start, slot = null).stored(), key = "k-1")
        val second = setAside(OutboxKind.takeMedication, take("k-2", at = start.plusSeconds(3600), slot = null).stored(), key = "k-2", minute = 1)
        replay.resendUnsent(listOf(first))
        history = """{"kind":"ad_hoc","at":"2026-12-22T08:00:00Z","status":"ad_hoc","intake":{"id":"i-1","scheduledFor":"2026-12-22T08:00:00Z","takenAt":"2026-12-22T08:00:00Z","skipped":false}}"""
        replay.resendUnsent(listOf(second))
        assertEquals(2, sentDoses().size)
        assertEquals(emptyList<UnsentEntry>(), entries())
    }

    @Test
    fun `a dose entered anew takes the place of the one that was given up`() = runBlocking {
        setAside(OutboxKind.takeMedication, take("k-1").stored(), key = "k-1")
        outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.takeMedication, payload = take("k-2", at = start.plusSeconds(600)).stored(), idempotencyKey = "k-2", createdAt = start.plusSeconds(600)))
        replay.runOnce()
        assertEquals(listOf("k-2"), sentDoses().indices.map(::keyInBody))
        assertEquals(emptyList<UnsentEntry>(), entries())
    }

    // MARK: - Discarding

    @Test
    fun `a discarded entry goes with what was written on it, and comes back as it stood`() = runBlocking {
        val (marker, value) = markerAndValue()
        val before = entries()
        val discarded = checkNotNull(replay.discardUnsent(marker))
        assertEquals("a value alone would name a marker nobody knows", 0, outbox.deadLetterCount())
        replay.restoreUnsent(discarded)
        assertEquals(before, entries())
        replay.runOnce()
        assertEquals("and still nothing sends them", emptyList<String>(), server.asked)
        assertNotNull(replay.discardUnsent(value))
        assertEquals(listOf(Subject.marker), entries().map { it.record.subject })
    }

    @Test
    fun `a value of a metric of one's own stands beside the metric`() = runBlocking {
        setAside(OutboxKind.createCustomMetric, CustomMetricOutboxPayloads.CreateCustomMetric(CustomMetricCreate("Grip", "kg")).stored(), clientEntityId = "optimistic-C")
        setAside(
            OutboxKind.createCustomMetricEntry,
            CustomMetricOutboxPayloads.CreateCustomMetricEntry("optimistic-C", CustomMetricEntryCreate(41.0, "2026-12-22T08:00:00Z"), entryID = "optimistic-E").stored(),
            minute = 1, clientEntityId = "optimistic-C",
        )
        assertEquals(listOf("Grip" to Value.Words("kg"), "Grip" to Value.Number(41.0, "kg")), entries().map { it.record.name to it.record.value }.sortedBy { "${it.second}" }.reversed())
    }
}
