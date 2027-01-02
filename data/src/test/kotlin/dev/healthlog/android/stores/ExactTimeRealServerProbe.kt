package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.services.*
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.context
import dev.healthlog.android.models.*
import dev.healthlog.android.repositories.*
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.*
import dev.healthlog.android.widgetshared.*
import java.net.HttpURLConnection
import java.time.*
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import mockwebserver3.RecordedRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExactTimeRealServerProbe {
    @get:Rule val server = TestServer()
    @get:Rule val folder = TemporaryFolder()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var isDown = false
    private var losesAnswers = false
    private var writes = 0
    private val sent = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val said = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var skew = 0L

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private fun forward(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        if (request.method != "GET" && "intake" in request.target) sent += request.target.substringBefore("?").substringAfterLast("/") + " " + listOf("scheduledFor", "forceSlotInstant", "extraDose").filter { "\"$it\":" in request.body?.utf8().orEmpty() && "\"$it\":null" !in request.body?.utf8().orEmpty() }
        val c = java.net.URL("http://127.0.0.1:55981" + request.target).openConnection() as HttpURLConnection
        c.requestMethod = request.method.let { if (it == "PATCH") "POST" else it }
        for ((n, v) in request.headers) if (n.lowercase() !in setOf("host", "content-length", "connection", "accept-encoding")) c.setRequestProperty(n, v)
        val body = request.body
        if (body != null && body.size > 0) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        if (request.method != "GET") { writes += 1; if (losesAnswers) return Answer.lost }
        if (request.method != "GET" && "intake" in request.target) said += "$status " + Regex("\"(status|reason|errorCode|alreadyTaken|slotInstant)\":(\"[^\"]*\"|[a-z]+)").findAll(text).joinToString(" ") { it.value }
        return Answer(status, text)
    }

    @Test
    fun probe() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.release()
        server.answer = ::forward
        try {
            runBlocking { withContext(Dispatchers.Main) { all() } }
        } finally { letGoOfMain(); main.close() }
    }

    /** What a person does in the web app: the same account, its own session. */
    private fun web(method: String, path: String, body: String? = null): String {
        val u = "http://127.0.0.1:55981"
        val args = mutableListOf("curl", "-sS", "-b", "../jar", "-X", method, "-H", "Origin: $u", "-H", "Content-Type: application/json", u + path)
        if (body != null) args += listOf("-d", body)
        return ProcessBuilder(args).redirectErrorStream(true).start().inputStream.use { it.readBytes().decodeToString() }
    }

    private suspend fun all() {
        val world = World(server, signedIn = false)
        val session = world.auth.login("tester@example.org", "correct horse battery")
        val zone = ZoneId.of(java.io.File("../zone").readText().trim())
        val version = org.json.JSONObject(web("GET", "/api/version")).getJSONObject("data")
        val features = version.getJSONArray("features").let { all -> List(all.length()) { all.getString(it) } }
        println("PROBE server ${version.getString("version")} ${version.optString("buildSha")} zone $zone")
        // As the app reads it from this server, nothing claimed.
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(features), it); KnownServerVersion.record(ServerVersionInfo(version.getString("version")), it) }
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val ledger = ResolvedDoseLedger(folder.newFile().also { it.delete() })
        val repo = MedicationsRepository(world.api, world.outbox, swr, ledger, defaults)
        val store = MedicationsStore(repo, swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults).also { it.profileTimeZoneProvider = { zone }; it.derivedIntakeSynthesisEnabledProvider = { false } }
        val user = (session as dev.healthlog.android.services.LoginOutcome.Session).session.user.id
        val replay = OutboxReplayService(outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { user }, clock = { Instant.now().plusSeconds(skew) }, pause = {})
        val told = mutableListOf<MedicationAlreadyTaken>()
        val givenUp = mutableListOf<OutboxDiscardNotice>()
        replay.setAlreadyTakenNotifier { told += it }
        replay.attachDiscardSink { givenUp += it }
        suspend fun drain(hours: Long) { skew += hours * 3600; repeat(3) { skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20) } }
        // As the app is wired: its own list learns of a dose at once.
        OwnDoseWrite.onRecorded = { dose -> withContext(Dispatchers.Main) { store.showHeldTake(dose) } }
        store.load(force = true)
        println("PROBE loaded ${store.medications.size}")
        val problems = mutableListOf<String>()
        val today = java.time.LocalDate.now(zone)
        val at = java.time.LocalTime.parse(java.io.File("../exact").readText().trim())
        val due = today.atTime(at).atZone(zone).toInstant()
        // name: plan, way the entry goes
        for (id in store.medications.sortedBy { it.name }.map { it.id }) {
            fun med() = store.medications.single { it.id == id }
            val name = med().name
            val way = name.substringAfter('-')
            suspend fun events() = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null || it.skipped }
            fun wrong(what: String) { problems += "$name: $what" }
            fun looksDone(what: String) {
                val row = store.derivedTodayIntakes.filter { it.medicationId == id }
                if (row.any { it.scheduledAt == due && it.status == IntakeStatus.pending }) wrong("$what: still open in the list of today")
                val settled = store.settledDoses()
                val shown = MedicationNextDose.settling(med(), settled, timeZone = zone, now = Instant.now())
                if (shown.nextDueAt == due) wrong("$what: still the next dose")
                if (store.tapDose(med()).recorded?.slotAt == due) wrong("$what: the button still means it")
                // A reminder that stands or was put off goes when the dose counts as done.
                val done = settled.filter { it.medicationId == id }.map { dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot(id, it.slotAt, if (it.isExtra) true else null) } +
                    dev.healthlog.android.services.MedicationReminderCompletion.resolvedSlots(row)
                if (done.none { it.isSlot(dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot(id, due)) }) wrong("$what: the reminder of it would ring on, done are $done")
            }
            delay(3000)
            sent.clear(); said.clear(); told.clear(); givenUp.clear(); skew = 0
            try {
                val before = events()
                val seen = "next=${med().nextDueAt} overdue=${med().nextDueOverdue}"
                val known = store.formDaySlots(med(), day = due) as IntakeSlotAttribution.DaySlots.Known
                val reach = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(known.slots, takenAt = due, Calendar(zone)))
                val w = IntakeFormWrite(IntakeSlotAttribution.resolve(due, reach, skipped = false, countNear = true, createdAt = med().createdAt), due, skipped = false, dose = "", configuredDose = "")
                isDown = way == "queue" || way == "long" || way == "web"
                losesAnswers = way == "lost" || way == "lostlong"
                val outcome = store.logIntakeFree(id, w.takenAt, w.skipped, w.scheduledFor, w.doseTaken, null, w.forceSlotInstant, w.extraDose)
                if (way != "online") looksDone("waiting")
                isDown = false; losesAnswers = false
                val web = if (way == "web") web("POST", "/api/medications/$id/intake", """{"takenAt":"${due.minusSeconds(300)}","scheduledFor":"$due"}""").take(160) else ""
                if (way != "online") drain(if (way == "queue" || way == "lost") 0 else 13)
                delay(1500)
                store.load(force = true)
                looksDone("sent")
                val added = events().filter { e -> before.none { it.id == e.id } }
                val held = world.outbox.unsentEntries()
                println("PROBE $name due=$due $seen wrote=${w.scheduledFor}/${w.forceSlotInstant}/${w.extraDose} said=$outcome sent=$sent answered=$said web=$web told=${told.size} given=${givenUp.size} held=${held.map { it.reason }} added=${added.map { "${it.scheduledFor}/${it.takenAt}" }} after: next=${med().nextDueAt} overdue=${med().nextDueOverdue} today=${store.todayIntakes.filter { it.medicationId == id }.map { "${it.scheduledAt}/${it.status}/${it.doseState?.slotInstant}" }}")
                if (added.size != 1) wrong("${added.size} new doses")
                // Before 1.51 the dose of a plan counted from the last one is filed a millisecond beside the open row of its slot.
                if (added.any { Duration.between(due, it.scheduledFor).abs() >= Duration.ofSeconds(1) }) wrong("booked on ${added.map { it.scheduledFor }}")
                if (held.isNotEmpty()) wrong("held: ${held.map { it.reason }}")
                held.forEach { replay.discardUnsent(it.id) }
            } catch (error: Throwable) { isDown = false; losesAnswers = false; wrong("$error") }
        }
        println("PROBE problems: ${problems.size}")
        problems.forEach { println("PROBE WRONG $it") }
        OwnDoseWrite.onRecorded = null
        assertEquals(emptyList<String>(), problems)
    }
}
