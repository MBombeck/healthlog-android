package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A read of today that left before the server had the undo answers with the
 * dose as taken. Whenever it comes back, that is the older word: the page, and
 * the reminders that are told of every change of it, never show the dose as
 * taken again, and no dose stands there twice.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UndoOutrunsAReadTest {
    @get:Rule
    val server = TestServer()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")
    private val now: Instant = Instant.parse("2026-12-23T09:30:00Z")
    private val morning: Instant = Instant.parse("2026-12-23T07:00:00Z")
    private val evening: Instant = Instant.parse("2026-12-23T19:00:00Z")
    private lateinit var doses: DoseServer

    /** A request that is kept waiting. */
    private class Held {
        val arrived = CountDownLatch(1)
        private val over = CountDownLatch(1)
        fun here() {
            arrived.countDown()
            check(over.await(20, TimeUnit.SECONDS)) { "nobody let it go" }
        }

        fun letGo() = over.countDown()
        suspend fun hasArrived() = withContext(Dispatchers.IO) { check(arrived.await(20, TimeUnit.SECONDS)) { "it never came" } }
    }

    /** The next read of today: the server reads it at once, and the answer is long on its way. */
    @Volatile
    private var read: Held? = null

    /** The undo, held before the server has it. */
    @Volatile
    private var undo: Held? = null

    /** What the server says to the undo in place of doing it. */
    private var refusal: Answer? = null

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.hold(now, berlin)
        server.answer = { request ->
            val url = request.url
            val isToday = request.method == "GET" && url.queryParameter("scope") == "today"
            if (request.method == "DELETE") undo?.here()
            val reply = refusal?.takeIf { request.method == "DELETE" } ?: doses.answer(
                request.method, url.encodedPath, url.queryParameterNames.associateWith { url.queryParameter(it) }, request.body?.utf8().orEmpty(),
            )?.let { Answer(it.status, it.body) }
            if (isToday) read?.let { held -> read = null; held.here() }
            when {
                reply != null -> reply
                url.encodedPath == "/api/medications" -> Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[]}]""")
                else -> Answer.data("[]")
            }
        }
    }

    @After
    fun release() {
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    /** When the read leaves, and when its answer is back. */
    private enum class Read { before, during, duringAndBackBeforeIt }
    private enum class Dose { onItsSlot, extra }
    private enum class Way { card, history }

    private val answers = mapOf(
        "accepted" to null,
        "refused" to Answer.refusal(422, "medications.intake.locked"),
        "changed since" to Answer.refusal(409, "medications.intake.changedSinceSeen"),
    )

    @Test
    fun `an answer from before the undo never counts after it`() {
        val wrong = mutableListOf<String>()
        for (way in Way.entries) for (dose in Dose.entries) for (time in Read.entries) for ((word, answer) in answers) {
            val name = "$way, $dose, read $time, $word"
            runCatching { runBlocking { withContext(Dispatchers.Main) { play(way, dose, time, answer) } } }
                .onSuccess { found -> wrong += found.distinct().map { "$name: $it" } }
                .onFailure { wrong += "$name: $it" }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun List<MedicationIntake>.said() = sortedBy { it.id }.map { "${it.id} ${it.status.rawValue}" }

    private suspend fun play(way: Way, dose: Dose, time: Read, answer: Answer?): List<String> {
        doses = DoseServer(slots = listOf(morning, evening), now = { now })
        refusal = null
        read = null
        undo = null
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(doses.features.toList()), it) }
        val world = World(server)
        val ledger = ResolvedDoseLedger(url = null)
        val repo = MedicationsRepository(world.api, world.outbox, SWRCoordinator(SWRCache.makeInMemory(context), Online), ledger, defaults)
        val store = MedicationsStore(repo, repo.swr, UndoCoordinator(), ledger, defaults)
        store.profileTimeZoneProvider = { berlin }
        store.derivedIntakeSynthesisEnabledProvider = { false }
        store.load(force = true)

        val planned = store.todayIntakes.first { it.scheduledAt == if (dose == Dose.extra) evening else morning }
        val token = checkNotNull(store.markIntakeQuickReturningUndo(planned.id, IntakeStatus.taken, now).second)
        settle()
        val taken = checkNotNull(token.mark.rowId)
        check(doses.live.single { it.id == taken }.takenAt != null && (dose == Dose.extra) == (taken != planned.id)) { "the dose is not as the case has it" }
        check(store.todayIntakes.single { it.id == taken }.status == IntakeStatus.taken) { "the page does not show the dose" }

        val wrong = mutableListOf<String>()
        // On the card the dose is open from the tap on, in the history it goes when the server has said so.
        var isOpen = false
        fun look(who: String) {
            val rows = store.todayIntakes
            if (rows.map { it.id }.toSet().size != rows.size) wrong += "$who twice"
            if (isOpen && answer == null && rows.any { it.id == taken && it.status == IntakeStatus.taken }) wrong += "$who taken again"
        }
        store.onIntakesDidChange = { look("the reminders are told:") }
        refusal = answer
        val heldRead = Held()
        val heldUndo = Held().takeIf { time != Read.before }
        undo = heldUndo
        val watch = CoroutineScope(Dispatchers.Main).launch { while (true) { look("the page shows it"); delay(1) } }

        try {
            suspend fun leave() {
                read = heldRead
                CoroutineScope(Dispatchers.Main).launch { store.load(force = true) }
                heldRead.hasArrived()
            }
            if (time == Read.before) leave()
            val undoing = CoroutineScope(Dispatchers.Main).launch {
                when (way) {
                    Way.card -> store.undoIntakeMark(token)
                    Way.history -> {
                        val row = doses.live.single { it.id == taken }
                        store.deleteIntake("med-1", taken, SeenIntake(row.scheduledFor, takenAt = row.takenAt, skipped = false, syncVersion = row.version), slotAt = row.scheduledFor)
                    }
                }
            }
            if (heldUndo != null) {
                heldUndo.hasArrived()
                isOpen = way == Way.card
                leave()
                if (time == Read.duringAndBackBeforeIt) {
                    heldRead.letGo()
                    settle()
                }
                heldUndo.letGo()
            }
            undoing.join()
            isOpen = true
            settle()
            heldRead.letGo()
            settle()
            val rows = doses.live.associate { it.id to if (it.takenAt != null) "taken" else "pending" }.toSortedMap().map { "${it.key} ${it.value}" }
            if (store.todayIntakes.said() != rows) wrong += "in the end ${store.todayIntakes.said()}, the server has $rows"
        } finally {
            heldRead.letGo()
            heldUndo?.letGo()
            watch.cancel()
            store.onIntakesDidChange = null
        }
        return wrong
    }

    /** Nothing more is asked for a while. A request that is held does not count. */
    private suspend fun settle() {
        do {
            val asked = server.requests.size
            delay(150)
        } while (server.requests.size != asked)
    }
}
