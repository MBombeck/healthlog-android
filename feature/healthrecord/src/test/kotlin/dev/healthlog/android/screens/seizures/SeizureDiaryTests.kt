package dev.healthlog.android.screens.seizures

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.seizures.SeizureAlertThreshold
import dev.healthlog.android.models.seizures.SeizureCertainty
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDiaryDTO
import dev.healthlog.android.models.seizures.SeizureDurationSource
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureIlaeClass
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueEffect
import dev.healthlog.android.models.seizures.SeizureSemiology
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.repositories.SeizuresModule
import dev.healthlog.android.repositories.SeizuresRepository
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.stores.SeizureTimerState
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** `SeizureDiaryTests.swift`: the wire of the diary, the timer and its writes. Side bar and links are the shell's. */
class SeizureDiaryTests : HealthRecordTest() {
    @get:Rule
    val folder = TemporaryFolder()

    private val worlds = mutableListOf<HealthRecordWorld>()

    @After
    fun close() = worlds.forEach { it.close() }

    private fun diary(): SeizureDiaryDTO = hlJson.decodeFromString(SeizureDiaryDTO.serializer(), DIARY)

    private fun <T> json(serializer: KSerializer<T>, value: T): JsonObject = hlJson.encodeToJsonElement(serializer, value).jsonObject

    private fun JsonObject.text(name: String): String? = get(name)?.jsonPrimitive?.content

    /** The diary of the Swift tests behind a real store. */
    private fun world(answer: Pair<Int, String> = 200 to """{"data":$DIARY,"error":null}"""): HealthRecordWorld =
        HealthRecordWorld().also { worlds += it }.apply { overrides["GET /api/seizures"] = answer }

    private fun store(world: HealthRecordWorld, directory: File = folder.newFolder()): SeizuresStore =
        SeizuresStore(repository = SeizuresRepository(world.container.api), directory = directory)

    /** The world is built before: it signs in on the thread it is built on. */
    private fun onStore(world: HealthRecordWorld = world(), body: suspend (SeizuresStore, HealthRecordWorld) -> Unit) = onMain { body(store(world), world) }

    @Test
    fun `the diary decodes, a broken event costs that event and an unknown word reads unrecognized`() {
        val diary = diary()
        assertEquals(3, diary.types.size)
        assertEquals(SeizureIlaeType.unrecognized, diary.types[2].ilaeType)
        assertEquals("newest first, the broken row left out", listOf("e2", "e1"), diary.events.map { it.id })
        val absence = diary.events.last()
        assertEquals("an unknown sign is left out", listOf(SeizureSemiology.staring), absence.semiology)
        assertEquals(6, absence.count)
        assertEquals(SeizureEventDTO.LoggedBy.delegate, absence.loggedBy)
        val tonic = diary.events.first()
        assertEquals(SeizureRescueEffect.stopped, tonic.rescueDoses.first().effect)
        assertEquals(true, tonic.flags.prolonged)
        assertEquals(setOf("e1"), diary.summary?.clusteredEventIDs)
        assertEquals(61, diary.summary?.streak?.longestFreeDays)
        assertEquals("the archived type stays out of the quick log", listOf("t1", "t2"), diary.activeTypes.map { it.id })
        assertEquals(SeizureAlertThreshold(seconds = 210, source = SeizureAlertThreshold.Source.usualPlusTwo), diary.types[0].alert)
    }

    @Test
    fun `the types of the ILAE stand in their classes, the parent first`() {
        assertEquals(22, SeizureIlaeType.entries.size - 1)
        assertEquals(SeizureIlaeType.focalUndetermined, SeizureIlaeType.types(SeizureIlaeClass.focal).first())
        assertTrue(SeizureIlaeType.absenceTypical in SeizureIlaeType.types(SeizureIlaeClass.generalized))
        assertEquals(listOf(SeizureIlaeType.unclassified), SeizureIlaeType.types(SeizureIlaeClass.unclassified))
        assertEquals(4, SeizureIlaeClass.choices.size)
    }

    @Test
    fun `offered only when the server says the module is on`() {
        assertTrue(SeizuresModule.isAvailable(mapOf("seizures" to true)))
        assertFalse(SeizuresModule.isAvailable(mapOf("seizures" to false)))
        assertFalse("an older server", SeizuresModule.isAvailable(mapOf("illness" to true)))
        assertFalse(SeizuresModule.isAvailable(null))
    }

    @Test
    fun `a stopped timer sends the exact start, a timed duration, witnessed and the stamped doses`() {
        val start = Instant.ofEpochSecond(1_800_000_000)
        val timer = SeizureTimerState(
            startedAt = start, typeProfileId = "t1", rescue = listOf(SeizureRescueDoseCreate.fromPlan(diary().types.first(), givenAt = start.plusSeconds(120))),
        )
        val body = json(SeizureEventWrite.serializer(), timer.write(stoppedAt = start.plusMillis(250_400)))
        assertEquals("EXACT", body.text("onsetPrecision"))
        assertEquals(250, body.getValue("durationSec").jsonPrimitive.int)
        assertEquals("TIMED", body.text("durationSource"))
        assertTrue(body.getValue("witnessed").jsonPrimitive.boolean)
        assertEquals("t1", body.text("typeProfileId"))
        val dose = body.getValue("rescueDoses").jsonArray.first().jsonObject
        assertEquals("m1", dose.text("medicationId"))
        assertEquals("BUCCAL", dose.text("route"))
        assertNull("an empty note is left out on a create", body["note"])
        assertEquals("a stop at once still counts one second", 1, timer.write(stoppedAt = start).durationSec)
    }

    @Test
    fun `create leaves out what is empty, a change sends a cleared field as null`() {
        val onset = "2026-11-20T10:00:00.000Z"
        val create = json(SeizureEventWrite.serializer(), SeizureEventWrite(mode = SeizureEventWrite.Mode.create, onsetAt = onset))
        assertNull(create["durationSec"])
        assertNull(create["typeProfileId"])
        assertEquals("no duration is an unknown one", "UNKNOWN", create.text("durationSource"))
        val update = json(SeizureEventWrite.serializer(), SeizureEventWrite(mode = SeizureEventWrite.Mode.update, onsetAt = onset, note = " "))
        for (name in listOf("durationSec", "typeProfileId", "witnessed")) assertEquals(name, JsonNull, update[name])
        assertEquals("an empty note clears it", "", update.text("note"))
        assertNull("doses are only written with a new seizure", update["rescueDoses"])
        val estimated = SeizureEventWrite(mode = SeizureEventWrite.Mode.create, onsetAt = "x", durationSec = 30, durationSource = SeizureDurationSource.unknown)
        assertEquals("a typed duration is never unknown", SeizureDurationSource.estimated, estimated.resolvedDurationSource)
    }

    @Test
    fun `a type write never touches the plan, and the rule keeps to the bounds of the server`() = onStore { store, world ->
        val type = json(
            SeizureTypeWrite.serializer(), SeizureTypeWrite(label = " Der Kleine ", ilaeType = SeizureIlaeType.focalImpaired, usualDurationSec = RecordPatchField.Clear),
        )
        assertEquals("Der Kleine", type.text("label"))
        assertEquals(JsonNull, type["usualDurationSec"])
        assertNull(type["rescuePlan"])
        assertNull(type["rescueMedicationId"])
        store.updateRule(SeizureClusterRule(count = 40, windowHours = 0))
        val rule = Json.parseToJsonElement(world.asked.single { it.path == "/api/seizures/settings" }.body).jsonObject
        assertEquals(20, rule.getValue("clusterCount").jsonPrimitive.int)
        assertEquals(1, rule.getValue("clusterWindowHours").jsonPrimitive.int)
    }

    @Test
    fun `the two fields of a duration read minutes and seconds`() {
        assertEquals(247, SeizurePresentation.seconds(minutes = "4", seconds = "7"))
        assertNull(SeizurePresentation.seconds(minutes = "", seconds = ""))
        assertNull(SeizurePresentation.seconds(minutes = "x", seconds = ""))
        assertNull("longer than a day", SeizurePresentation.seconds(minutes = "1441", seconds = "0"))
        assertEquals("4" to "7", SeizurePresentation.split(247))
        assertEquals("4:07", SeizureDateFormat.clock(247))
        assertEquals("1:02:07", SeizureDateFormat.clock(3727))
    }

    @Test
    fun `the plan stands only while a timer runs past the threshold`() {
        val alert = SeizureAlertThreshold(seconds = 210, source = SeizureAlertThreshold.Source.usualPlusTwo)
        assertFalse(SeizurePresentation.isOverThreshold(elapsed = 209, alert = alert, isRunning = true))
        assertTrue(SeizurePresentation.isOverThreshold(elapsed = 210, alert = alert, isRunning = true))
        assertFalse(SeizurePresentation.isOverThreshold(elapsed = 999, alert = alert, isRunning = false))
        assertTrue("five minutes without a type", SeizurePresentation.isOverThreshold(elapsed = 300, alert = null, isRunning = true))
        assertTrue("3:30" in SeizurePresentation.thresholdLine(alert))
    }

    @Test
    fun `a row names the type, else the ILAE, else no type, and says one quiet word`() {
        val diary = diary()
        val absence = diary.events.last()
        assertEquals("Absence", SeizurePresentation.typeName(absence, diary))
        val untyped = SeizureEventDTO(id = "x", onsetAt = "2026-11-20T10:00:00.000Z")
        assertEquals(localized("seizures.untyped"), SeizurePresentation.typeName(untyped, diary))
        assertEquals(localized("seizures.list.cluster"), SeizurePresentation.status(absence, clustered = true))
        val suspected = SeizureEventDTO(id = "y", onsetAt = "2026-11-20T10:00:00.000Z", certainty = SeizureCertainty.suspected)
        assertEquals(SeizureCertainty.suspected.label, SeizurePresentation.status(suspected, clustered = true))
        assertTrue("Robin" in SeizurePresentation.loggedBy(absence).orEmpty())
    }

    @Test
    fun `the number to call follows the region, and an unknown region gets none`() {
        val expected = mapOf("DE" to "112", "MX" to "911", "AR" to "107", "ES" to "112", "GB" to "999", "KR" to "119", "419" to null, "" to null, "TV" to null)
        for ((region, number) in expected) assertEquals(region, number, SeizurePresentation.emergencyNumber(region))
        assertNull(SeizurePresentation.emergencyNumber(null))
        assertEquals("tel:112", SeizurePresentation.callURL("1 1 2"))
        assertNull(SeizurePresentation.callURL(""))
    }

    @Test
    fun `the first stop freezes the end, and every attempt is the first one under one key`() = onStore { store, world ->
        store.load()
        val start = Instant.ofEpochSecond(1_790_000_000)
        store.startTimer(at = start)
        val key = store.timer?.idempotencyKey
        world.overrides["POST /api/seizures/events"] = 500 to """{"data":null,"error":"boom"}"""
        assertNull(store.stopTimer(at = start.plusSeconds(42)))
        val stopped = checkNotNull(store.timer)
        assertFalse(stopped.isRunning)
        assertEquals("the timer survives a failed stop", key, stopped.idempotencyKey)
        assertEquals("the clock stays at the stop", 42, stopped.elapsed(at = start.plusSeconds(900)))
        assertFalse(SeizurePresentation.isOverThreshold(elapsed = 900, alert = null, isRunning = stopped.isRunning))
        store.pick(typeId = "t2")
        store.stampRescue(at = start.plusSeconds(300))
        assertEquals("a stopped timer keeps what its stop froze", stopped, store.timer)
        world.overrides["POST /api/seizures/events"] =
            201 to """{"data":{"id":"new","onsetAt":"2026-11-20T10:00:00.000Z","durationSec":42,"durationSource":"TIMED"},"error":null}"""
        assertEquals("new", store.stopTimer(at = start.plusSeconds(900))?.id)
        assertNull(store.timer)
        assertEquals("new", store.lastRecorded?.id)
        val sent = world.asked.filter { it.method == "POST" && it.path == "/api/seizures/events" }
        assertTrue("$sent", sent.size >= 2)
        assertEquals("one key", setOf(key?.raw), sent.map { it.key }.toSet())
        assertEquals("every attempt is the first attempt", 1, sent.map { it.body }.toSet().size)
        assertEquals(42, Json.parseToJsonElement(sent.last().body).jsonObject.getValue("durationSec").jsonPrimitive.int)
    }

    @Test
    fun `a diary that is off is no error`() = onStore(world(403 to """{"data":null,"error":"off","meta":{"errorCode":"seizures.disabled","module":"seizures"}}""")) { store, _ ->
        store.load()
        assertTrue(store.isDisabled)
        assertNull(store.lastError)
        assertNull(store.diary)
    }

    @Test
    fun `the quick log picks the type of the newest seizure and stamps the drug of its plan`() = onStore { store, _ ->
        store.load()
        assertEquals("the newest seizure was of this type", "t1", store.pickedTypeId)
        store.startTimer()
        store.stampRescue()
        assertEquals("Buccolam", store.timer?.rescue?.first()?.medicationName)
        store.pick(typeId = "t2")
        store.stampRescue()
        assertEquals("a type without a plan drug stamps nothing", 1, store.timer?.rescue?.size)
        store.clearOnLogout()
        assertNull(store.timer)
        assertNull(store.diary)
    }

    @Test
    fun `a running timer outlives the app and is gone after discard or sign-out`() = onStore { _, world ->
        val directory = folder.newFolder()
        val first = store(world, directory)
        first.load()
        first.startTimer(at = Instant.ofEpochSecond(1_790_000_000))
        first.stampRescue(at = Instant.ofEpochSecond(1_790_000_060))
        val running = checkNotNull(first.timer)
        assertEquals(1, running.rescue.size)
        val relaunched = store(world, directory)
        assertEquals("start, type, doses and key come back", running, relaunched.timer)
        relaunched.discardTimer()
        assertNull(store(world, directory).timer)
        val again = store(world, directory)
        again.startTimer()
        assertNotNull(store(world, directory).timer)
        again.clearOnLogout()
        assertEquals("sign-out leaves no timer behind", emptyList<File>(), directory.listFiles().orEmpty().toList())
    }

    @Test
    fun `older seizures come 90 days at a time and stay beside the diary`() = onStore { store, world ->
        store.load()
        assertTrue(store.canLoadOlder)
        store.loadOlder()
        val asked = world.asked.last { it.path.startsWith("/api/seizures") }
        assertTrue(asked.path, asked.path.startsWith("/api/seizures?from="))
        assertEquals(180, store.reachDays)
        assertEquals("what both hold stands once", listOf("e2", "e1"), store.events.map { it.id })
        assertTrue(Duration.between(Instant.parse(query(asked.path, "from")), Instant.parse(query(asked.path, "to"))).toDays() in 90..91)
    }

    private fun query(path: String, name: String): String =
        java.net.URLDecoder.decode(path.substringAfter("$name=").substringBefore('&'), Charsets.UTF_8.name())

    private companion object {
        /** `SeizureDiaryTests.diaryJSON`. Invented values only. */
        const val DIARY = """{
          "types":[
            {"id":"t1","label":"Der Große","ilaeType":"GENERALIZED_TC","usualDurationSec":90,
             "rescuePlan":"Buccolam 7,5 mg in die Wangentasche, Notruf nach 5 Minuten.","rescueMedicationId":"m1",
             "rescueMedicationName":"Buccolam","rescueDoseAmount":7.5,"rescueDoseUnit":"mg","rescueRoute":"BUCCAL",
             "sortOrder":0,"archived":false,"alert":{"seconds":210,"source":"usualPlusTwo"}},
            {"id":"t2","label":"Absence","ilaeType":"ABSENCE_TYPICAL","usualDurationSec":null,"rescuePlan":null,
             "rescueMedicationId":null,"rescueMedicationName":null,"rescueDoseAmount":null,"rescueDoseUnit":null,
             "rescueRoute":null,"sortOrder":1,"archived":false,"alert":{"seconds":600,"source":"t1"}},
            {"id":"t3","label":null,"ilaeType":"SOMETHING_NEW","sortOrder":2,"archived":true,"alert":{"seconds":300,"source":"generic"}}
          ],
          "settings":{"rule":{"count":2,"windowHours":24},"niceRule":{"count":3,"windowHours":24}},
          "events":[
            {"id":"e1","typeProfileId":"t2","ilaeType":null,"effectiveIlaeType":"ABSENCE_TYPICAL","onsetAt":"2026-11-10T07:00:00.000Z",
             "onsetPrecision":"APPROX","durationSec":null,"durationSource":"UNKNOWN","count":6,"certainty":"CONFIRMED",
             "sleepState":"AWAKE","semiology":["STARING","NEW_SIGN"],"triggers":["SLEEP_DEPRIVATION"],
             "postictal":[],"injuries":[],"incontinence":null,"emergency":"NONE",
             "witnessed":true,"witnessRole":"PARENT","witnessNote":null,"loggedBy":"delegate","loggedByViewer":false,
             "loggedByName":"Robin","source":"MANUAL","note":null,"rescueDoses":[],"flags":{"overT1":null,"prolonged":null},
             "createdAt":"2026-11-10T07:10:00.000Z","updatedAt":"2026-11-10T07:10:00.000Z"},
            {"id":"e2","typeProfileId":"t1","ilaeType":null,"effectiveIlaeType":"GENERALIZED_TC","onsetAt":"2026-11-18T21:04:00.000Z",
             "onsetPrecision":"EXACT","durationSec":250,"durationSource":"TIMED","count":1,"certainty":"CONFIRMED",
             "sleepState":"ASLEEP","semiology":["TONIC","CLONIC"],"triggers":[],"postictal":["SLEEP"],"injuries":["TONGUE_BITE"],
             "emergency":"EMS_CALLED","witnessed":true,"witnessRole":"PARENT","loggedBy":"owner","loggedByViewer":true,
             "loggedByName":null,"source":"MANUAL","note":"Nachts","flags":{"overT1":false,"prolonged":true},
             "rescueDoses":[{"id":"d1","eventId":"e2","medicationId":"m1","medicationName":"Buccolam","doseAmount":7.5,
               "doseUnit":"mg","route":"BUCCAL","givenAt":"2026-11-18T21:08:00.000Z","givenBy":"PARENT","effect":"STOPPED",
               "seizureEndedAt":null,"intakeEventId":"i1"}],
             "createdAt":"2026-11-18T21:09:00.000Z","updatedAt":"2026-11-18T21:09:00.000Z"},
            {"typeProfileId":"t1","onsetAt":"broken, no id"}
          ],
          "summary":{"from":"2026-08-23T00:00:00.000Z","days":90,"seizures":7,"suspected":1,"seizureDays":2,
            "streak":{"daysSinceLast":2,"lastAt":"2026-11-18T21:04:00.000Z","longestFreeDays":61},
            "clusters":[{"startAt":"2026-11-10T07:00:00.000Z","endAt":"2026-11-10T07:00:00.000Z","seizureCount":6,"eventIds":["e1"]}],
            "niceClusterCount":1},
          "truncated":false}"""
    }
}
