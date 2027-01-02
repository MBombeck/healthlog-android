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
class MixedPlansRealServerProbe {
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
        suspend fun drain() = repeat(3) { skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20) }
        store.load(force = true)
        println("PROBE loaded ${store.medications.size}")
        val problems = mutableListOf<String>()
        val today = java.time.LocalDate.now(zone)
        // name: way, doses of today taken before (a: none, b: the one at 00:30), days since the start, minutes ahead
        for (id in store.medications.sortedBy { it.name }.map { it.id }) {
            fun med() = store.medications.single { it.id == id }
            val name = med().name
            val t = med().schedule.entries.single { it.cadence is Cadence.Rolling }.effectiveTimes.single()
            val due = today.atTime(t.hour, t.minute).atZone(zone).toInstant()
            suspend fun events() = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null || it.skipped }
            fun rows() = store.todayIntakes.filter { it.medicationId == id }.map { "${it.scheduledAt}/${it.status}/${it.doseState?.state}" }
            fun wrong(what: String) { problems += "$name: $what" }
            delay(3000)
            sent.clear(); said.clear()
            try {
                val before = events()
                val seen = "next=${med().nextDueAt} overdue=${med().nextDueOverdue} today=${rows()}"
                if (med().nextDueAt != due) wrong("next is ${med().nextDueAt}, not $due")
                if (store.todayIntakes.none { it.medicationId == id && it.scheduledAt == due && it.status == IntakeStatus.pending }) wrong("$due is not open in the list of today")
                // What rings: as the app plans it from the list of the server.
                suspend fun rings(what: String) {
                    val window = repo.resolvedSlots().medications.filter { it.medicationId == id }.flatMap { it.slots }
                    val planned = repo.openSlotsAhead(id, Instant.now())
                    val named = listOf(NamedDoses(id, med().schedule, window.map { it.slotInstant } + planned))
                    println("PROBE $name $what history names $planned")
                    val settled = window.filter { it.isResolved }.map { dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot(id, it.slotInstant) }
                    val alarms = DoseAlarmPlan.plan(listOf(med()), Instant.now(), zone, zone, resolved = settled, named = named)
                    println("PROBE $name $what rings ${alarms.map { "${it.occurrence} until ${it.closesAt}" }} window ${window.map { "${it.slotInstant}/${it.state}" }}")
                    val counted = alarms.filter { it.occurrence.atZone(zone).let { c -> c.hour == t.hour && c.minute == t.minute } }.map { it.occurrence }
                    // As if a dose of the other plan came first and the medication named that one.
                    val behind = DoseAlarmPlan.plan(listOf(med().copy(nextDueAt = null)), Instant.now(), zone, zone, resolved = settled, named = named).map { it.occurrence }
                    if (what == "before" && due > Instant.now().plusSeconds(60) && due !in behind) wrong("does not ring without being the next: $behind")
                    if (what == "before" && counted.firstOrNull() != due) wrong("rings for $counted")
                    if (what == "after" && counted.any { it < due.plusSeconds(2 * 86400) }) wrong("rings again at $counted")
                }
                rings("before")
                val meant = store.tapDose(med()).recorded
                if (meant?.slotAt != due) wrong("the button means ${meant?.slotAt}")
                val outcome = when (name.substringBefore('-')) {
                    // The button records what it names, right or wrong.
                    "card" -> meant?.let { store.markIntakeQuick(it.id, IntakeStatus.taken) } ?: "no dose to tap"
                    "form" -> {
                        val now = Instant.now()
                        val known = store.formDaySlots(med(), day = now) as IntakeSlotAttribution.DaySlots.Known
                        val reach = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(known.slots, takenAt = now, Calendar(zone)))
                        val w = IntakeFormWrite(IntakeSlotAttribution.resolve(now, reach, skipped = false, countNear = true, createdAt = med().createdAt), now, skipped = false, dose = "", configuredDose = "")
                        store.logIntakeFree(id, w.takenAt, w.skipped, w.scheduledFor, w.doseTaken, null, w.forceSlotInstant, w.extraDose)
                    }
                    else -> runCatching { repo.recordFromReminderReturningReceipt(id, due, IntakeStatus.taken, Instant.now(), idempotencyKey = IdempotencyKey()) }
                }
                delay(1500)
                store.load(force = true)
                val added = events().filter { e -> before.none { it.id == e.id } }
                println("PROBE $name due=$due before: $seen means=${meant?.slotAt} said=$outcome sent=$sent answered=$said added=${added.map { "${it.scheduledFor}/${it.takenAt}" }} after: next=${med().nextDueAt} overdue=${med().nextDueOverdue} today=${rows()}")
                rings("after")
                if (added.size != 1) wrong("${added.size} new doses")
                if (added.any { it.scheduledFor != due }) wrong("booked on ${added.map { it.scheduledFor }}")
                if (med().nextDueOverdue == true || (med().nextDueAt ?: Instant.EPOCH) <= Instant.now()) wrong("still asks for ${med().nextDueAt}")
                if (store.tapDose(med()).recorded?.slotAt == due) wrong("offered again")
                if (store.todayIntakes.any { it.medicationId == id && it.scheduledAt == due && it.status == IntakeStatus.pending }) wrong("$due is still open in the list of today")
            } catch (error: Throwable) { wrong("$error") }
        }
        println("PROBE problems: ${problems.size}")
        problems.forEach { println("PROBE WRONG $it") }
        assertEquals(emptyList<String>(), problems)
    }
}
