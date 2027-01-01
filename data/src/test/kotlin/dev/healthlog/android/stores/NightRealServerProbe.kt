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
class NightRealServerProbe {
    @get:Rule val server = TestServer()
    @get:Rule val folder = TemporaryFolder()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var isDown = false
    private var losesAnswers = false
    private var writes = 0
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
        val undo = UndoCoordinator()
        val store = MedicationsStore(repo, swr, undoCoordinator = undo, resolvedDoseLedger = ledger, capabilityDefaults = defaults).also { it.profileTimeZoneProvider = { berlin }; it.derivedIntakeSynthesisEnabledProvider = { false } }
        val user = (session as dev.healthlog.android.services.LoginOutcome.Session).session.user.id
        val replay = OutboxReplayService(outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { user }, clock = { Instant.now().plusSeconds(skew) }, pause = {})
        val told = mutableListOf<MedicationAlreadyTaken>()
        val givenUp = mutableListOf<OutboxDiscardNotice>()
        replay.setAlreadyTakenNotifier { told += it }
        replay.attachDiscardSink { givenUp += it }
        suspend fun drain() = repeat(3) {
            skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20)
            println("PROBE   pass: " + world.outbox.snapshot().map { "${it.kind} ${it.createdAt} attempts ${it.attempts} error ${it.lastError}" })
        }
        store.load(force = true)
        println("PROBE loaded ${store.medications.size}")
        val problems = mutableListOf<String>()
        for (id in store.medications.map { it.id }) {
            fun med() = store.medications.single { it.id == id }
            val name = med().name
            suspend fun events() = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null || it.skipped }
            suspend fun list() = events().map { "${it.scheduledFor}/${it.takenAt}/${it.skipped}" }.sorted()
            suspend fun counts() = repo.compliance(id).let { "7: ${it.compliance7} 30: ${it.compliance30} days: ${it.dailyCompliance.filterValues { day -> day.expected + day.taken + day.skipped > 0 }}" }
            fun same(what: String, before: Any?, after: Any?) { if (before != after) problems += "$name: $what was $before, is $after" }
            delay(1500)
            told.clear(); givenUp.clear()
            skew = 0
            try {
                when (name) {
                    // As if nobody had tapped, in the list and in the adherence.
                    "undoskip", "undotake" -> {
                        val due = checkNotNull(med().nextDueAt)
                        val (list, counts) = list() to counts()
                        val dose = checkNotNull(store.tapDose(med()).recorded)
                        val (outcome, mark) = store.markIntakeQuickReturningUndo(dose.id, if (name == "undoskip") IntakeStatus.skipped else IntakeStatus.taken)
                        val between = counts()
                        store.undoIntakeMark(checkNotNull(mark) { "$outcome" }); delay(1500); store.load(force = true)
                        println("PROBE $name before $counts between $between")
                        same("list", list, list()); same("adherence", counts, counts()); same("next dose", due, med().nextDueAt)
                        if (between == counts) problems += "$name: the dose never counted"
                    }
                    "editback", "deletedtake", "deletedskip" -> {
                        val dose = checkNotNull(store.tapDose(med()).recorded)
                        store.markIntakeQuick(dose.id, if (name == "deletedskip") IntakeStatus.skipped else IntakeStatus.taken); delay(1500)
                        val (list, counts) = list() to counts()
                        val event = events().single()
                        if (name == "editback") {
                            val first = checkNotNull(event.takenAt)
                            println("PROBE $name ${store.editIntakeTakenAt(id, event.id, first.minusSeconds(1800), SeenIntake.shown(event))}"); delay(1500)
                            val moved = events().single()
                            same("corrected", first.minusSeconds(1800), moved.takenAt)
                            println("PROBE $name back ${store.editIntakeTakenAt(id, event.id, first, SeenIntake.shown(moved))}")
                        } else {
                            println("PROBE $name ${store.deleteIntake(id, event.id, SeenIntake.shown(event), slotAt = event.scheduledFor)}"); delay(1500)
                            same("deleted", emptyList<String>(), list())
                            store.offerUndoForDeletedIntake(event, id) {}
                            undo.performUndo()
                        }
                        delay(1500); store.load(force = true)
                        println("PROBE $name before $list $counts")
                        same("list", list, list()); same("adherence", counts, counts())
                    }
                    // Seven hours before its time it is an extra dose, exactly six it is the planned one.
                    "early7", "early7queued", "early7overnight", "early6" -> {
                        val due = checkNotNull(med().nextDueAt)
                        val at = if (name == "early6") due.minusSeconds(6 * 3600) else Instant.now()
                        println("PROBE $name due $due, taken $at, ${Duration.between(at, due)} ahead")
                        isDown = name == "early7queued" || name == "early7overnight"
                        val said = runCatching { repo.recordFromReminderReturningReceipt(id, due, IntakeStatus.taken, at, idempotencyKey = IdempotencyKey()) }
                        if (name == "early7overnight") skew = 13 * 3600L
                        isDown = false; drain(); delay(1500); store.load(force = true)
                        println("PROBE $name $said rows ${list()} next ${med().nextDueAt}")
                        same("doses", 1, events().size)
                        same("left and given up", "0 0", "${world.outbox.snapshot().size} ${givenUp.size}")
                        if (name == "early6") { if (events().single().scheduledFor != due) problems += "$name: on ${events().single().scheduledFor}" } else same("the planned dose stays open", due, med().nextDueAt)
                    }
                    // As needed: under a minute one dose, from a minute on two, whatever key and way.
                    else -> {
                        val apart = name.substringAfter('-').toLong()
                        val first = Instant.now().minusSeconds(3600)
                        isDown = name.startsWith("queued") || name.startsWith("overnight")
                        val said = if (name.startsWith("samekey")) {
                            val key = IdempotencyKey()
                            List(2) { runCatching { repo.logIntakeReturningSlot(id, null, first.plusSeconds(it * apart), false, idempotencyKey = key) } }
                        } else {
                            List(2) { store.logIntakeFree(id, takenAt = first.plusSeconds(it * apart), skipped = false) }
                        }
                        isDown = false
                        val waited = world.outbox.snapshot().size
                        // After a night the phone looks at the history before it sends.
                        if (name.startsWith("overnight")) skew = 13 * 3600L
                        drain(); delay(1500); store.load(force = true)
                        println("PROBE $name $said waited $waited told ${told.size} given up $givenUp rows ${list()}")
                        same("doses", if (apart < 60 || name.startsWith("samekey")) 1 else 2, events().size)
                        same("left and given up", "0 0", "${world.outbox.snapshot().size} ${givenUp.size}")
                    }
                }
            } catch (error: Throwable) { problems += "$name: $error" }
        }
        // What a server without the doses of 1.51 is known to answer otherwise is said, and does not fail the run.
        val (known, wrong) = problems.partition { Regex(System.getenv("KNOWN").orEmpty().ifEmpty { "(?!)" }).containsMatchIn(it) }
        println("PROBE problems: ${wrong.size}, expected on this server: ${known.size}")
        wrong.forEach { println("PROBE WRONG $it") }; known.forEach { println("PROBE expected $it") }
        assertEquals(emptyList<String>(), wrong)
    }
}
