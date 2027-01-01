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
class OverdueRealServerProbe {
    @get:Rule val server = TestServer()
    @get:Rule val folder = TemporaryFolder()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var isDown = false
    private var losesAnswers = false
    private var writes = 0
    private var tells = false
    @Volatile private var skew = 0L

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private fun forward(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        val c = java.net.URL("http://127.0.0.1:55981" + request.target).openConnection() as HttpURLConnection
        c.requestMethod = request.method.let { if (it == "PATCH") "POST" else it }
        for ((n, v) in request.headers) if (n.lowercase() !in setOf("host", "content-length", "connection", "accept-encoding")) c.setRequestProperty(n, v)
        val body = request.body
        if (body != null && body.size > 0) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        if (tells && (request.method != "GET" || "dose-history" in request.target)) println("PROBE   ${request.method} ${request.target} ${body?.toByteArray()?.decodeToString().orEmpty()} -> $status ${text.take(1300)}")
        if (request.method != "GET") { writes += 1; if (losesAnswers) return Answer.lost }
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

    private suspend fun all() {
        val world = World(server, signedIn = false)
        val session = world.auth.login("tester@example.org", "correct horse battery")
        val berlin = ZoneId.of("Europe/Berlin")
        val features = world.api.fetchServerVersion().features.also { println("PROBE the server can ${MedicationCapabilities.flags(it)}") }
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(features), it); KnownServerVersion.record(ServerVersionInfo("1.51.0"), it) }
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val ledger = ResolvedDoseLedger(folder.newFile().also { it.delete() })
        val repo = MedicationsRepository(world.api, world.outbox, swr, ledger, defaults)
        val store = MedicationsStore(repo, swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults).also { it.profileTimeZoneProvider = { berlin }; it.derivedIntakeSynthesisEnabledProvider = { false } }
        val user = (session as dev.healthlog.android.services.LoginOutcome.Session).session.user.id
        val replay = OutboxReplayService(outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { user }, clock = { Instant.now().plusSeconds(skew) }, pause = {})
        store.load(force = true)
        println("PROBE loaded ${store.medications.size}")
        val problems = mutableListOf<String>()
        for (id in store.medications.map { it.id }) {
            fun med() = store.medications.single { it.id == id }
            val name = med().name
            val due = checkNotNull(med().nextDueAt)
            val meant = store.tapDose(med()).recorded
            if (meant?.slotAt != due) { problems += "$name: tap means ${meant?.slotAt}, server names $due"; continue }
            val said = when (name.substringBefore('-')) {
                "tap" -> "${store.markIntakeQuick(meant.id, IntakeStatus.taken)}"
                "skip" -> "${store.markIntakeQuick(meant.id, IntakeStatus.skipped)}"
                "undotake", "undoskip", "undoqueued" -> {
                    val status = if (name.startsWith("undoskip")) IntakeStatus.skipped else IntakeStatus.taken
                    isDown = name.startsWith("undoqueued")
                    val (outcome, undo) = store.markIntakeQuickReturningUndo(meant.id, status)
                    store.undoIntakeMark(checkNotNull(undo) { "$name $outcome" })
                    isDown = false
                    repeat(2) { skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20) }
                    "$outcome, left ${world.outbox.snapshot().size}"
                }
                "form" -> {
                    val now = Instant.now()
                    tells = true
                    val known = store.formDaySlots(med(), day = now) as IntakeSlotAttribution.DaySlots.Known
                    val reach = IntakeSlotAttribution.DaySlots.Known(IntakeSlotAttribution.inReach(known.slots, takenAt = now, Calendar(berlin)))
                    val w = IntakeFormWrite(IntakeSlotAttribution.resolve(now, reach, skipped = false, countNear = true), now, skipped = false, dose = "", configuredDose = "")
                    println("PROBE   $name known=${known.slots} reach=${reach.slots.map { it.instant }} sends=$w")
                    "${store.logIntakeFree(id, w.takenAt, w.skipped, w.scheduledFor, w.doseTaken, null, w.forceSlotInstant, w.extraDose)}".also { tells = false }
                }
                "queue" -> {
                    isDown = true
                    val queued = store.markIntakeQuick(meant.id, IntakeStatus.taken)
                    val again = store.markIntakeQuick(meant.id, IntakeStatus.taken)
                    isDown = false
                    val before = writes
                    // The server books it and the answer never arrives; then the queue sends it again.
                    losesAnswers = true
                    replay.runOnce(); while (replay.isRunning) delay(20)
                    losesAnswers = false
                    val lost = writes - before
                    val open = "${world.outbox.snapshot().size}/${world.outbox.deadLetterCount()}"
                    repeat(3) { skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20) }
                    "$queued, $again, lost $lost, afterFirst $open, sent ${writes - before}, left ${world.outbox.snapshot().size}, given up ${world.outbox.deadLetterCount()}"
                }
                else -> coroutineScope {
                    val one = async { store.markIntakeQuick(meant.id, IntakeStatus.taken) }
                    val two = async { store.markIntakeQuick(meant.id, IntakeStatus.taken) }
                    val both = "${one.await()}, ${two.await()}"
                    // A second phone that still shows the dose as open.
                    val other = runCatching { repo.recordFromReminderReturningReceipt(id, due, IntakeStatus.taken, Instant.now(), idempotencyKey = IdempotencyKey()) }
                    "$both, other phone: ${other.exceptionOrNull()?.javaClass?.simpleName ?: "ok"}"
                }
            }
            // The server takes sixty writes a minute.
            delay(1500)
            store.load(force = true)
            val events = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null || it.skipped }
            val next = med().nextDueAt
            val after = store.tapDose(med()).named?.slotAt
            println("PROBE $name due=$due said=$said rows=${events.map { "${it.scheduledFor}/${if (it.skipped) "skipped" else "taken"}" }} next=$next overdue=${med().nextDueOverdue} tap=$after")
            if (name.startsWith("form-") || (name.startsWith("tap-") && name.endsWith("-0"))) {
                val today = store.todayIntakes.filter { it.medicationId == id }.map { "${it.scheduledAt}/${it.status}/${it.doseState?.state}/taken ${it.takenAt}" }
                tells = true
                repo.doseHistory(medicationID = id, from = due.minusSeconds(12 * 86400), to = Instant.now().plusSeconds(86400), withEarlierSlots = true)
                tells = false
                println("PROBE   $name after: today=$today adherence=${repo.compliance(medicationID = id)} row=${repo.complianceSummary().filter { id in it.toString() }}")
            }
            if (name.startsWith("undo")) {
                // As if nobody had tapped: no dose, the same one due, and the button means it again.
                if (events.any { it.scheduledFor == due }) problems += "$name: still ${events.map { it.scheduledFor }}"
                if (next != due) problems += "$name: next is $next, was $due"
                if (after != due) problems += "$name: the button means $after"
                continue
            }
            if (events.count { it.scheduledFor == due } != 1) problems += "$name: ${events.size} doses"
            val hadOne = name.split("-")[1] == "rolling"
            if (events.size != if (hadOne) 2 else 1) problems += "$name: booked on ${events.map { it.scheduledFor }}"
            if (next == null || next <= Instant.now()) problems += "$name: next is $next"
            if (after == due) problems += "$name: offered again"
        }
        // What a server without the doses of 1.51 is known to answer otherwise is said, and does not fail the run.
        val (known, wrong) = problems.partition { Regex(System.getenv("KNOWN").orEmpty().ifEmpty { "(?!)" }).containsMatchIn(it) }
        println("PROBE problems: ${wrong.size}, expected on this server: ${known.size}")
        wrong.forEach { println("PROBE WRONG $it") }; known.forEach { println("PROBE expected $it") }
        assertEquals(emptyList<String>(), wrong)
    }
}
