package dev.healthlog.android.stores

import androidx.compose.runtime.derivedStateOf
import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.DoseAlarmPlan
import dev.healthlog.android.models.IntakeFormWrite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationDoseHistoryEnvelope
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.repositories.IntakeAnsweredSlot
import dev.healthlog.android.repositories.IntakeUndoPrecondition
import dev.healthlog.android.repositories.IntakeWriteRefusal
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxDiscardNotice
import dev.healthlog.android.repositories.OutboxHoldReason
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.about
import dev.healthlog.android.repositories.attachDiscardSink
import dev.healthlog.android.repositories.discardUnsent
import dev.healthlog.android.repositories.intakeMark
import dev.healthlog.android.repositories.logIntakeReturningSlot
import dev.healthlog.android.repositories.reconcileOwnDoseNotes
import dev.healthlog.android.repositories.recordFromReminder
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.resendUnsent
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.repositories.setAlreadyTakenNotifier
import dev.healthlog.android.repositories.setDosesSettledNotifier
import dev.healthlog.android.repositories.unsentEntries
import dev.healthlog.android.screens.medications.ActiveMedicationsSection
import dev.healthlog.android.screens.medications.MedicationInventorySection
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.ResolvedDose
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The rules every way to a dose has to keep, against [DoseServer], which writes
 * over a recorded dose as readily as the real one when it is asked to by the id
 * of a row:
 *
 * 1. A dose somebody recorded is never replaced and never deleted by a write
 *    that did not mean it: not late, not from the queue, not from another phone.
 * 2. Taken and skipped go by the slot. No request names a row for them, but the
 *    correction of a dose the page shows as taken, and that one never waits.
 * 3. A write that is refused is told, and the page then shows what the server has.
 *    One that landed is not told as refused, whatever became of its answer.
 * 4. A tap is one dose, however often it is sent.
 * 5. A dose that waits or is under way does not show as open.
 * 6. A dose lies on the one that was tapped or nowhere, and says nothing about another.
 *
 * A new way to a dose belongs into [ways]; the last test finds one that goes
 * past the repository.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DoseSafetyTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val berlin = ZoneId.of("Europe/Berlin")
    private val morning: Instant = Instant.parse("2026-12-23T07:00:00Z")
    private val noon: Instant = Instant.parse("2026-12-23T11:00:00Z")
    private val evening: Instant = Instant.parse("2026-12-23T19:00:00Z")

    /** Half past ten in Berlin: the morning is late, noon opens in half an hour. */
    private val start: Instant = Instant.parse("2026-12-23T09:30:00Z")
    private var now: Instant = start
        set(value) {
            field = value
            HLClock.hold(value, berlin)
        }
    private lateinit var doses: DoseServer
    private lateinit var zoneBefore: ProfileTimeZoneBox

    /** No request arrives. */
    private var isDown = false

    /** Every request arrives, and no answer comes back. */
    private var losesAnswers = false
    private var whenAsked: (RecordedRequest) -> Unit = {}

    /** Said in the place of the server. */
    private var instead: (RecordedRequest) -> Answer? = { null }
    private val answered = ConcurrentHashMap<List<String>, DoseServer.Reply>()

    /** The history cannot be read, everything else can. */
    private var hidesHistory = false

    /** What the medication says about its plan, `HH:mm`. */
    private var times = emptyList<String>()

    @Before
    fun prepare() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        now = start
        zoneBefore = ProfileTimeZoneBox.shared
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults()).also { it.update(berlin) }
        begin()
        server.answer = ::answer
    }

    @After
    fun release() {
        ProfileTimeZoneBox.shared = zoneBefore
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    /** A server on which nothing has been taken yet. */
    private fun begin(slots: List<Instant> = listOf(morning, noon, evening), opens: Duration = Duration.ofHours(1), features: Set<String> = DoseServer.ALL) {
        doses = DoseServer(slots = slots, opens = opens, now = { now }).also { it.features = features }
        isDown = false
        losesAnswers = false
        hidesHistory = false
        times = emptyList()
        whenAsked = {}
        instead = { null }
        answered.clear()
        server.requests.clear()
    }

    /** The process ends at this request, before the server has read it or before its answer is back. */
    private class End(val before: (RecordedRequest) -> Boolean = { false }, val after: (RecordedRequest) -> Boolean = { false }) {
        val reached = CountDownLatch(1)
        private val over = CountDownLatch(1)

        /** What the phone has on its disk, asked while the request is on its way. */
        var onDisk: suspend () -> List<OutboxKind> = { emptyList() }

        /** The request the process ended at, with what lay on the disk by then. */
        @Volatile
        var held = ""
        var stored = emptyList<OutboxKind>()
        fun hold(request: RecordedRequest): Answer {
            stored = runBlocking { onDisk() }
            held = "${request.method} ${request.url.encodedPath}"
            reached.countDown()
            over.await()
            return Answer.lost
        }
        fun letGo() = over.countDown()
    }

    @Volatile
    private var end: End? = null

    private fun answer(request: RecordedRequest): Answer {
        end?.let { if (it.before(request)) return it.hold(request) }
        return reply(request).also { _ -> end?.let { if (it.after(request)) return it.hold(request) } }
    }

    private fun reply(request: RecordedRequest): Answer {
        whenAsked(request)
        if (isDown) return Answer(503)
        instead(request)?.let { return it }
        val url = request.url
        if (hidesHistory && request.method == "GET" && url.encodedPath == "/api/medications/med-1/intake") return Answer(500)
        val query = url.queryParameterNames.associateWith { url.queryParameter(it) }
        // `idempotency.ts`: the same request once more gets the same answer, also when that was a refusal.
        val body = request.body?.utf8().orEmpty()
        val cell = request.headers["Idempotency-Key"]?.let { listOf(it, request.method, url.encodedPath, body) }
        val reply = cell?.let(answered::get) ?: doses.answer(request.method, url.encodedPath, query, body)
        if (cell != null && reply != null) answered[cell] = reply
        return when {
            losesAnswers && request.method != "GET" -> Answer(503)
            reply != null -> Answer(reply.status, reply.body)
            url.encodedPath == "/api/medications" ->
                Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[$schedule]}]""")
            else -> Answer.data("[]")
        }
    }

    private val schedule: String
        get() = if (times.isEmpty()) "" else """{"windowStart":"${times.first()}","timesOfDay":[${times.joinToString(",") { "\"$it\"" }}]}"""

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    /** One phone: its own queue, notes and pages. */
    private inner class Phone(
        /** False: the server has not said what it can do, as in the first moments after a sign-in. */
        knowsTheServer: Boolean = true,
    ) {
        val world = World(server)
        val ledger = ResolvedDoseLedger(folder.root.resolve("${UUID.randomUUID()}.json"))
        val undo = UndoCoordinator()

        /** The doses taken from a notification. */
        val external = ExternalTakeLog(folder.root.resolve("${UUID.randomUUID()}-takes.json"))
        val told = mutableListOf<MedicationAlreadyTaken>()
        val givenUp = mutableListOf<OutboxDiscardNotice>()
        val defaults = InMemoryUserDefaults().also {
            if (!knowsTheServer) return@also
            MedicationCapabilities.record(MedicationCapabilities.flags(doses.features.toList()), it)
            KnownServerVersion.record(ServerVersionInfo(if (doses.isBefore149) "1.48.0" else "1.51.0"), it)
        }
        val repo: MedicationsRepository = repository(ledger)
        val store: MedicationsStore = pages(repo, ledger)
        val replay = OutboxReplayService(
            outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {},
        )

        fun repository(ledger: ResolvedDoseLedger) =
            MedicationsRepository(world.api, world.outbox, SWRCoordinator(SWRCache.makeInMemory(context), Online), ledger, defaults)

        fun pages(repo: MedicationsRepository, ledger: ResolvedDoseLedger) = MedicationsStore(repo, repo.swr, undo, ledger, defaults, external).also {
            it.profileTimeZoneProvider = { berlin }
            // The server lists every dose of the day.
            it.derivedIntakeSynthesisEnabledProvider = { false }
        }

        suspend fun open(): Phone {
            replay.attachDiscardSink { givenUp += it }
            replay.setAlreadyTakenNotifier { told += it }
            store.load(force = true)
            openHistory()
            return this
        }

        /** What the page of the medication shows, by the ids of its rows. It stays until the page reads again. */
        var page = emptyMap<String, SeenIntake>()

        /** The page of the medication: both kinds of its history. */
        suspend fun openHistory() {
            page = repo.intakeHistory(medicationID = "med-1", limit = 30).events.associate { it.id to SeenIntake.shown(it) }
            repo.doseHistory(medicationID = "med-1", now = now)
        }

        /** The buttons of a row of the history. */
        suspend fun mark(id: String, status: IntakeStatus, slot: Instant, at: Instant = now): WriteOutcome =
            store.markIntakeRetroactively("med-1", id, status, scheduledAt = slot, shown = page.getValue(id), now = at)

        suspend fun delete(id: String, slot: Instant): WriteOutcome = store.deleteIntake("med-1", id, shown = page.getValue(id), slotAt = slot)

        /** Another time. The page shows it at once. */
        suspend fun correct(id: String, takenAt: Instant): WriteOutcome =
            store.editIntakeTakenAt("med-1", id, takenAt = takenAt, shown = page.getValue(id), now = now).also {
                if (it.didLand) page = page + (id to page.getValue(id).copy(takenAt = takenAt))
            }

        fun row(slot: Instant): MedicationIntake = store.todayIntakes.first { it.scheduledAt == slot }

        /** What the page says about the slot once nothing is under way any more. */
        suspend fun shows(slot: Instant): String {
            settle()
            val row = store.todayIntakes.firstOrNull { it.scheduledAt == slot } ?: return "nothing"
            return row.takenAt?.let { "${row.status.rawValue} $it" } ?: row.status.rawValue
        }

        suspend fun settle() {
            do {
                val asked = server.requests.size
                delay(120)
                store.awaitAuthenticatedSessionQuiescence()
            } while (server.requests.size != asked || store.isLoading)
        }

        private suspend fun quiet() {
            do delay(20) while (replay.isRunning)
        }

        suspend fun sendWhatWaits() {
            // A pass the queue asked for by itself may be the one that does the work.
            quiet()
            now = now.plusSeconds(120)
            replay.runOnce()
            quiet()
            store.load(force = true)
        }

        suspend fun waiting(): List<OutboxKind> = world.outbox.snapshot().map { it.kind }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    /** Taken and skipped by the id of a row: what must not be sent. The row a snooze names is untouched by it. */
    private fun byRow(): List<String> = server.requests.filter { request ->
        val body = request.body?.utf8().orEmpty()
        (request.method == "POST" && request.url.encodedPath == "/api/medications/intake" && "snoozed" !in body) ||
            (request.method == "PUT" && "\"skipped\"" in body)
    }.map { "${it.method} ${it.url.encodedPath} ${it.body?.utf8()}" }

    // MARK: - Every way to a dose

    private suspend fun said(body: suspend () -> WriteOutcome): HLError? = (body() as? WriteOutcome.Failed)?.error

    /** What the way was told, or null when the write landed or waits. */
    private suspend fun reminder(body: suspend () -> Unit): HLError? = try {
        body()
        null
    } catch (already: MedicationAlreadyTaken) {
        already.notice
    } catch (error: HLError) {
        error.takeUnless { it.shouldPersistToOutbox }
    }

    private fun through(name: String, body: suspend Phone.(Instant) -> HLError?): Pair<String, suspend Phone.(Instant) -> HLError?> = name to body

    private fun ways(status: IntakeStatus) = mapOf(
        through("a card") { slot -> said { store.markIntakeQuickUndoable(row(slot).id, status, now) } },
        through("a card for a dose without a row") { slot ->
            said { store.markIntakeQuickUndoable(MedicationIntake.synthesizedPlaceholderID("med-1", slot), status, now) }
        },
        through("a mark without an undo") { slot -> said { store.markIntakeQuick(row(slot).id, status, now) } },
        through("the history") { slot -> said { mark(row(slot).id, status, slot) } },
        through("the form") { slot ->
            said { store.logIntakeFree("med-1", takenAt = now, skipped = status == IntakeStatus.skipped, scheduledFor = slot) }
        },
        through("a reminder") { slot -> reminder { repo.recordFromReminder("med-1", slot, status, takenAt = now) } },
    )

    private val skips = ways(IntakeStatus.skipped)
    private val takes = ways(IntakeStatus.taken)
    private val allWays = skips.mapKeys { "skipped by ${it.key}" } + takes.mapKeys { "taken by ${it.key}" }

    // MARK: - 1 and 3: what somebody recorded stays, and the refusal is told

    @Test
    fun `no way writes over a dose somebody took since the page was read`() = onMain {
        for (features in listOf(DoseServer.ALL, emptySet())) for ((name, way) in allWays) {
            val what = "$name, ${if (features.isEmpty()) "server before 1.49" else "server of today"}"
            begin(features = features)
            val phone = Phone().open()
            val earlier = morning.plusSeconds(600)
            doses.takenElsewhere(morning, earlier)
            val before = doses.at(morning)

            val told = phone.way(morning)
            assertEquals("$what: the dose stands as it was", before, doses.at(morning))
            assertEquals("$what: told", MedicationAlreadyTaken.errorCode, (told as? HLError.Server)?.code)
            assertEquals("$what: nothing waits for another try", emptyList<OutboxKind>(), phone.waiting())
            if ("reminder" in name) phone.store.load(force = true)
            assertEquals("$what: the page shows the dose", "taken $earlier", phone.shows(morning))
            if ("reminder" !in name) assertEquals("$what: the reason is still there to read", told, phone.store.error)
            assertNull("$what: nothing of this phone to undo", phone.undo.current)
            assertEquals("$what: by its slot", emptyList<String>(), byRow())
        }
    }

    /** The refusal tells the phone of the dose. Neither the stored list nor an answer from before may offer it once more. */
    @Test
    fun `a dose the refusal told of is not open again before the server is read`() = onMain {
        for (since in listOf(0L, 60L)) for ((name, way) in allWays) {
            if ("reminder" in name) continue
            val what = "$name, $since s after the list"
            begin()
            val phone = Phone().open()
            val earlier = morning.plusSeconds(600)
            doses.takenElsewhere(morning, earlier)
            now = start.plusSeconds(since)
            // The write is answered, the read after it is not.
            instead = { if (it.method == "GET" && server.requests.any { sent -> sent.method != "GET" }) Answer(503) else null }
            phone.way(morning)
            assertEquals(what, "taken $earlier", phone.shows(morning))
        }
    }

    @Test
    fun `nor does a list that was asked for before the refusal open it`() = onMain {
        for (late in listOf(0L, 60L)) {
            begin()
            val phone = Phone().open()
            val earlier = morning.plusSeconds(600)
            val arrives = CountDownLatch(1)
            val isAsked = CountDownLatch(1)
            val old = doses.answer("GET", "/api/medications/intake", mapOf("scope" to "today"), "")!!
            instead = {
                if (it.method != "GET" || it.url.queryParameter("scope") != "today") {
                    null
                } else if (isAsked.count == 1L) {
                    isAsked.countDown()
                    arrives.await(20, TimeUnit.SECONDS)
                    Answer(old.status, old.body)
                } else {
                    Answer(503)
                }
            }
            val load = async { phone.store.load(force = true) }
            withContext(Dispatchers.IO) { isAsked.await(20, TimeUnit.SECONDS) }
            doses.takenElsewhere(morning, earlier)
            now = start.plusSeconds(5)
            phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.skipped, now)
            now = now.plusSeconds(late)
            arrives.countDown()
            load.await()
            assertEquals("the list came $late s after the refusal", "taken $earlier", phone.shows(morning))
        }
    }

    @Test
    fun `nor does one that waited in the queue`() = onMain {
        for (features in listOf(DoseServer.ALL, emptySet())) for ((name, way) in allWays) {
            val what = "$name, ${if (features.isEmpty()) "server before 1.49" else "server of today"}"
            begin(features = features)
            val phone = Phone().open()
            isDown = true
            assertNull("$what: it waits", phone.way(morning))
            assertEquals(what, 1, phone.waiting().size)
            isDown = false
            val meanwhile = now.plusSeconds(60)
            doses.takenElsewhere(morning, meanwhile)
            val before = doses.at(morning)

            phone.sendWhatWaits()
            assertEquals("$what: the dose stands as it was", before, doses.at(morning))
            assertEquals("$what: told, with the time of the first dose", listOf(meanwhile), phone.told.map { it.takenAt })
            assertEquals("$what: done", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: the page shows the dose", "taken $meanwhile", phone.shows(morning))
            assertEquals("$what: by its slot", emptyList<String>(), byRow())
        }
    }

    @Test
    fun `late as it is, a dose that is still open is answered, at once or from the queue`() = onMain {
        for (waits in listOf(false, true)) for ((name, way) in allWays) {
            begin()
            val phone = Phone().open()
            isDown = waits
            assertNull(name, phone.way(morning))
            if (waits) {
                // The others have no row of the list in their hands. The note settles it with the next load.
                if (listOf("form", "reminder", "without a row").none { it in name }) {
                    assertEquals("$name shows as done while it waits", name.substringBefore(' '), phone.row(morning).status.rawValue)
                }
                assertTrue("$name is noted on the phone", phone.ledger.contains("med-1", morning))
                isDown = false
                phone.sendWhatWaits()
            }
            val row = checkNotNull(doses.at(morning))
            assertEquals("$name, waited $waits", name.startsWith("skipped"), row.skipped)
            assertEquals("$name, waited $waits", name.startsWith("taken"), row.takenAt != null)
            assertEquals("one row for the slot", 1, doses.live.count { it.scheduledFor == morning })
            assertEquals("the other doses are as open as before", listOf(false, false), listOf(noon, evening).map { doses.at(it)?.holdsAnswer })
            assertEquals(emptyList<String>(), byRow())
            assertEquals(emptyList<OutboxDiscardNotice>(), phone.givenUp)
        }
    }

    @Test
    fun `a late dose says when it was taken, and one that was only forgotten its plan`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, now)
        assertEquals("not on time at eight", start, doses.at(morning)?.takenAt)
        phone.mark(phone.row(noon).id, IntakeStatus.taken, noon, at = noon.plusSeconds(7200))
        assertEquals(noon, doses.at(noon)?.takenAt)
    }

    // MARK: - 2: the correction of a recorded dose

    @Test
    fun `a dose the page shows as taken can be called skipped, now`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, now)
        phone.openHistory()
        val row = checkNotNull(doses.at(morning))
        assertEquals(WriteOutcome.Success, phone.mark(row.id, IntakeStatus.skipped, morning))
        assertTrue(doses.at(morning)?.skipped == true)
        assertEquals("the one write that names the row", 1, byRow().size)
    }

    @Test
    fun `but not later, when nobody knows what the row holds`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, now)
        phone.openHistory()
        val row = checkNotNull(doses.at(morning))
        isDown = true
        val outcome = phone.mark(row.id, IntakeStatus.skipped, morning)
        assertTrue("$outcome", (outcome as WriteOutcome.Failed).error is HLError.NotPersisted)
        assertEquals("told", outcome.error, phone.store.error)
        assertEquals("nothing waits", emptyList<OutboxKind>(), phone.waiting())
        assertEquals("taken $start", phone.shows(morning))

        // An hour later the page still shows the old dose, and the row holds another one.
        isDown = false
        now = now.plusSeconds(3600)
        val other = now.minusSeconds(300)
        doses.changedElsewhere(row.id, takenAt = other)
        val refused = phone.mark(row.id, IntakeStatus.skipped, morning)
        assertEquals(HLError.WriteConflictUnresolved(IntakeUndoPrecondition.changedSinceSeenCode), (refused as WriteOutcome.Failed).error)
        assertEquals("the other dose stands", other, doses.at(morning)?.takenAt)
        assertEquals("and stays refused until the page is read again", refused, phone.mark(row.id, IntakeStatus.skipped, morning))
        assertEquals(other, doses.at(morning)?.takenAt)
    }

    @Test
    fun `a dose the server recorded by itself gives way to the person`() = onMain {
        doses.takenElsewhere(morning, morning)
        doses.rows.replaceAll { if (it.scheduledFor == morning) it.copy(autoRecorded = true, takenVia = "AUTO") else it }
        val phone = Phone().open()
        assertEquals(WriteOutcome.Success, phone.mark(phone.row(morning).id, IntakeStatus.skipped, morning))
        assertTrue(doses.at(morning)?.skipped == true)
        assertEquals(emptyList<String>(), byRow())
    }

    @Test
    fun `another time that waited is written only on the dose it was meant for`() = onMain {
        val halfPast = morning.plusSeconds(1800)
        fun event(what: String, body: (id: String) -> Unit) = what to body
        for ((what, meanwhile) in listOf(
            event("nothing happened") {},
            event("it was taken at another time") { doses.changedElsewhere(it, takenAt = noon.minusSeconds(60)) },
            event("it was skipped") { doses.changedElsewhere(it, takenAt = null, skipped = true) },
            event("it was deleted") { doses.deletedElsewhere(it) },
        )) {
            begin()
            doses.takenElsewhere(morning, morning)
            val phone = Phone().open()
            val id = phone.row(morning).id
            isDown = true
            assertEquals(what, WriteOutcome.Queued, phone.correct(id, halfPast))
            isDown = false
            meanwhile(id)
            val before = doses.rows.first { it.id == id }
            phone.sendWhatWaits()
            val after = doses.rows.first { it.id == id }
            if (what == "nothing happened") {
                assertEquals(what, halfPast, after.takenAt)
                assertEquals(what, emptyList<OutboxDiscardNotice>(), phone.givenUp)
            } else {
                assertEquals("$what: untouched", before, after)
                assertEquals("$what: told", listOf(OutboxKind.updateIntake.rawValue), phone.givenUp.map { it.kind })
            }
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    @Test
    fun `two corrections in a row that waited both land, and one whose answer was lost is not a conflict`() = onMain {
        doses.takenElsewhere(morning, morning)
        val phone = Phone().open()
        val id = phone.row(morning).id
        isDown = true
        phone.correct(id, morning.plusSeconds(600))
        phone.correct(id, morning.plusSeconds(1200))
        isDown = false
        phone.sendWhatWaits()
        assertEquals(morning.plusSeconds(1200), doses.at(morning)?.takenAt)

        losesAnswers = true
        assertEquals(WriteOutcome.Queued, phone.correct(id, morning.plusSeconds(1800)))
        losesAnswers = false
        val written = doses.at(morning)
        phone.sendWhatWaits()
        assertEquals("not written twice", written, doses.at(morning))
        assertEquals(emptyList<OutboxDiscardNotice>(), phone.givenUp)
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
    }

    /** The form reads the day over the open page, and the page shows none of what it found. */
    @Test
    fun `what the form or another page has read since does not speak for the page`() = onMain {
        for (reader in listOf("the form", "the page once more")) for (action in listOf("skip", "delete", "another time")) {
            val what = "$action after $reader"
            begin()
            if (action == "another time") doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = morning)
            val phone = Phone().open()
            val id = phone.row(morning).id
            val shown = phone.page
            doses.changedElsewhere(id, takenAt = start.minusSeconds(60))
            val before = doses.at(morning)
            if (reader == "the form") phone.store.daySlots("med-1", day = now) else phone.openHistory()
            phone.page = shown

            val outcome = when (action) {
                "skip" -> phone.mark(id, IntakeStatus.skipped, morning)
                "delete" -> phone.delete(id, morning)
                else -> phone.correct(id, morning.plusSeconds(300))
            }
            assertTrue("$what: refused, $outcome", outcome is WriteOutcome.Failed)
            assertEquals("$what: told", (outcome as WriteOutcome.Failed).error, phone.store.error)
            assertEquals("$what: the dose stands", before, doses.at(morning))
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    /** The two minutes a page counts as fresh are no licence to take a dose out of the record. */
    @Test
    fun `a dose called skipped is read first, however fresh the page is`() = onMain {
        doses.takenElsewhere(morning, morning)
        val phone = Phone().open()
        val id = phone.row(morning).id
        now = now.plusSeconds(5)
        doses.changedElsewhere(id, takenAt = noon.minusSeconds(3600))
        val before = doses.at(morning)
        assertTrue(phone.mark(id, IntakeStatus.skipped, morning) is WriteOutcome.Failed)
        assertEquals("the dose somebody corrected a moment ago stands", before, doses.at(morning))
        assertEquals(emptyList<String>(), byRow())
    }

    // MARK: - 6: the plan has changed since

    @Test
    fun `a skip never lands on another dose than the one that was tapped`() = onMain {
        val nine = morning.plusSeconds(3600)
        for (features in listOf(DoseServer.ALL, emptySet())) for (waits in listOf(false, true)) for ((name, way) in skips) {
            val what = "$name, waited $waits, ${if (features.isEmpty()) "server before 1.49" else "server of today"}"
            begin(features = features)
            val phone = Phone().open()
            // From eight to nine, on the web. The dose of eight stays open.
            doses.replanned(listOf(nine, noon, evening))
            isDown = waits
            val told = phone.way(morning)
            if (waits) {
                assertNull("$what: it waits", told)
                isDown = false
                phone.sendWhatWaits()
                val kind = if ("form" in name) OutboxKind.logMedicationIntake else OutboxKind.takeMedication
                assertEquals("$what: told", listOf(kind.rawValue), phone.givenUp.map { it.kind })
            } else {
                assertEquals("$what: told", IntakeWriteRefusal.onAnotherDoseCode, (told as? HLError.Server)?.code)
            }
            assertTrue("$what: nothing at nine", doses.live.none { it.scheduledFor == nine && it.holdsAnswer })
            assertFalse("$what: eight is as open as before", checkNotNull(doses.at(morning)).holdsAnswer)
            assertEquals("$what: and shown so", "pending", phone.shows(morning))
            assertFalse("$what: no note of it", phone.ledger.contains("med-1", morning))
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: by its slot", emptyList<String>(), byRow())
        }
    }

    @Test
    fun `a stray skip that cannot be taken back at once goes with the queue, and one of somebody else stays`() = onMain {
        val nine = morning.plusSeconds(3600)
        val phone = Phone().open()
        doses.replanned(listOf(nine, noon, evening))
        whenAsked = { if (it.method == "DELETE") isDown = true }
        assertTrue(phone.mark(phone.row(morning).id, IntakeStatus.skipped, morning) is WriteOutcome.Failed)
        assertTrue("it lies there", doses.at(nine)?.skipped == true)
        assertEquals(listOf(OutboxKind.deleteIntake), phone.waiting())
        whenAsked = {}
        isDown = false
        phone.sendWhatWaits()
        assertFalse(doses.at(nine)?.holdsAnswer == true)

        // Nine o'clock was skipped on purpose, and the page shows it.
        begin()
        doses.replanned(listOf(nine, noon, evening))
        doses.skippedElsewhere(nine)
        val other = Phone().open()
        assertTrue(other.mark(other.row(morning).id, IntakeStatus.skipped, morning) is WriteOutcome.Failed)
        assertTrue("that skip stands", doses.at(nine)?.skipped == true)
        assertFalse(checkNotNull(doses.at(morning)).holdsAnswer)
    }

    /**
     * A plan every three days on a server before 1.51: it finds the dose before, which was taken, and stores nothing.
     * The entry stays on the phone, and once the server is updated "send again" stores it.
     */
    @Test
    fun `a take the server puts on the dose of an earlier day does not count as taken`() = onMain {
        for (waits in listOf(false, true)) for ((name, way) in takes) {
            val what = "$name, waited $waits"
            begin()
            val phone = Phone().open()
            val before = morning.minus(Duration.ofDays(3))
            val found = """"takenAt":"$before","takenVia":"APP","slotInstant":"$before""""
            instead = { request ->
                when {
                    request.method != "POST" -> null
                    request.url.encodedPath.endsWith("/bulk") ->
                        Answer.data("""{"processed":1,"entries":[{"index":0,"status":"alreadyTaken","id":"row-0","syncVersion":1,$found}]}""")
                    else -> Answer.data("""{"id":"row-0","medicationId":"med-1","scheduledFor":"$before","skipped":false,"syncVersion":1,"alreadyTaken":true,$found}""")
                }
            }
            isDown = waits
            val told = phone.way(morning)
            if (waits) {
                assertNull("$what: it waits", told)
                isDown = false
                phone.sendWhatWaits()
                assertEquals("$what: told", 1, phone.givenUp.size)
                assertEquals("$what: not as a dose that was taken", 0, phone.told.size)
            } else {
                assertEquals("$what: told", IntakeWriteRefusal.onAnotherDoseCode, (told as? HLError.Server)?.code)
            }
            if ("reminder" in name) phone.store.load(force = true)
            assertEquals("$what: shown as open", "pending", phone.shows(morning))
            assertFalse("$what: no note of it", phone.ledger.contains("med-1", morning))
            if (!waits) continue
            val kept = phone.world.outbox.deadLetteredOperations().single()
            instead = { null }
            phone.replay.resendUnsent(listOf(kept.id))
            phone.sendWhatWaits()
            assertEquals("$what: stored after the update", 1, doses.live.count { it.holdsTake })
            assertTrue(what, checkNotNull(doses.at(morning)).holdsTake)
        }
    }

    /** Early and on the web, on a plan that counts from the last dose: the server files it when it was taken. That is this dose. */
    @Test
    fun `a dose taken elsewhere some hours early is the one that was tapped`() {
        val early = MedicationAlreadyTaken(takenAt = morning, source = "WEB", slot = IntakeAnsweredSlot.Slot(morning))
        assertSame(early, early.about(named = morning.plusSeconds(400 * 60), skipped = false))
    }

    /** The server finds the dose of nine and says that it was taken. That is not said about the one of eight, and an old server would erase it. */
    @Test
    fun `a skip whose place in the plan is gone neither erases the dose that was taken there nor shows as that dose`() = onMain {
        val nine = morning.plusSeconds(3600)
        for (features in listOf(DoseServer.ALL, emptySet())) for (waits in listOf(false, true)) for ((name, way) in skips) {
            val what = "$name, waited $waits, ${if (features.isEmpty()) "server before 1.49" else "server of today"}"
            begin(features = features)
            val phone = Phone().open()
            doses.replanned(listOf(nine, noon, evening))
            times = listOf("09:00", "12:00", "20:00")
            doses.takenElsewhere(nine, nine.plusSeconds(60))
            val before = doses.at(nine)
            isDown = waits
            val told = phone.way(morning)
            if (waits) {
                assertNull("$what: it waits", told)
                isDown = false
                phone.sendWhatWaits()
                assertEquals("$what: told", 1, phone.givenUp.size)
                assertEquals("$what: not as a dose that was taken", 0, phone.told.size)
            } else {
                assertEquals("$what: told", IntakeWriteRefusal.onAnotherDoseCode, (told as? HLError.Server)?.code)
            }
            assertEquals("$what: the dose of nine stands", before, doses.at(nine))
            assertFalse("$what: eight is as open as before", checkNotNull(doses.at(morning)).holdsAnswer)
            assertEquals("$what: and shown so", "pending", phone.shows(morning))
            assertFalse("$what: no note of it", phone.ledger.contains("med-1", morning))
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    @Test
    fun `a dose that was taken stays with the one it was meant for, and a skip where the plan has nothing near`() = onMain {
        for ((name, way) in takes) {
            begin()
            val phone = Phone().open()
            doses.replanned(listOf(morning.plusSeconds(3600), noon, evening))
            assertNull(name, phone.way(morning))
            assertTrue(name, doses.at(morning)?.holdsTake == true)
        }
        begin()
        val phone = Phone().open()
        doses.replanned(listOf(evening))
        assertEquals(WriteOutcome.Success, phone.mark(phone.row(morning).id, IntakeStatus.skipped, morning))
        assertTrue(doses.at(morning)?.skipped == true)
    }

    // MARK: - A server that writes over a dose

    @Test
    fun `before an old server gets a dose the app looks as far back as the slot, and sends nothing when it cannot`() = onMain {
        for (knows in listOf(true, false)) for ((name, way) in allWays) {
            val what = "$name, knows the server $knows"
            // Every way begins at half past ten: once noon has opened, a dose taken then is the one of noon.
            now = start
            begin(features = emptySet())
            val phone = Phone(knowsTheServer = knows).open()
            // More doses since than one page of the history holds.
            repeat(450) { doses.takenBeside(at = morning.plusSeconds(60L + it)) }
            doses.takenElsewhere(morning, morning)
            val before = doses.at(morning)
            assertEquals("$what: told", MedicationAlreadyTaken.errorCode, (phone.way(morning) as? HLError.Server)?.code)
            assertEquals("$what: the dose stands", before, doses.at(morning))

            begin(features = emptySet())
            val blind = Phone(knowsTheServer = knows).open()
            hidesHistory = true
            assertNull("$what: it waits", blind.way(morning))
            assertEquals("$what: nothing went out", emptyList<String>(), server.asked.filter { !it.startsWith("GET") })
            assertEquals(what, 1, blind.waiting().size)
            hidesHistory = false
            blind.sendWhatWaits()
            assertTrue("$what: and lands later, given up ${blind.givenUp}, told ${blind.told}, there ${doses.at(morning)}, waits ${blind.world.outbox.snapshot()}, asked ${server.asked}", doses.at(morning)?.holdsAnswer == true)
        }
    }

    /** Eight is still open at half past ten, and the dose of half past nine lies nearer to the tap. */
    @Test
    fun `an old server that goes by the time puts no dose on another one that was taken`() = onMain {
        val halfPastNine = morning.plusSeconds(5400)
        for (waits in listOf(false, true)) for ((name, way) in allWays) {
            val what = "$name, waited $waits"
            begin(slots = listOf(morning, halfPastNine, evening), features = emptySet())
            times = listOf("08:00", "09:30", "20:00")
            val phone = Phone().open()
            doses.takenElsewhere(halfPastNine, halfPastNine)
            val before = doses.at(halfPastNine)
            isDown = waits
            assertNull(what, phone.way(morning))
            isDown = false
            if (waits) phone.sendWhatWaits()
            assertEquals("$what: the other dose stands", before, doses.at(halfPastNine))
            val row = checkNotNull(doses.at(morning))
            assertEquals("$what: and this one is where it was meant", name.startsWith("skipped") to name.startsWith("taken"), row.skipped to row.holdsTake)
            assertEquals(what, emptyList<OutboxDiscardNotice>(), phone.givenUp)
        }
    }

    @Test
    fun `an extra dose replaces no other one, and an old server that cannot tell them apart does not get it`() = onMain {
        for (features in listOf(DoseServer.ALL, emptySet())) {
            val what = if (features.isEmpty()) "server before 1.49" else "server of today"
            begin(features = features)
            times = listOf("08:00", "12:00", "20:00")
            val phone = Phone().open()
            doses.takenElsewhere(morning, morning)
            val before = doses.at(morning)
            val outcome = phone.store.logIntakeFree("med-1", takenAt = now, skipped = false, extraDose = true)
            assertEquals("$what: the first dose stands", before, doses.at(morning))
            if (features.isEmpty()) {
                assertEquals("$what: told", IntakeWriteRefusal.onAnotherDoseCode, ((outcome as WriteOutcome.Failed).error as? HLError.Server)?.code)
                assertEquals(what, outcome.error, phone.store.error)
                assertEquals(what, 1, doses.live.count { it.holdsTake })
            } else {
                assertEquals(what, WriteOutcome.Success, outcome)
                assertEquals("$what: both are there", 2, doses.live.count { it.holdsTake })
            }
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }

        // Taken as needed there is no plan it could be mistaken for.
        begin(slots = emptyList(), features = emptySet())
        doses.takenBeside(morning)
        val phone = Phone().open()
        assertEquals(WriteOutcome.Success, phone.store.logIntakeFree("med-1", takenAt = now, skipped = false, extraDose = true))
        assertEquals(2, doses.live.count { it.holdsTake })
    }

    // MARK: - Deleting and taking back

    @Test
    fun `the history deletes the entry it shows and no dose recorded since`() = onMain {
        for (features in listOf(DoseServer.ALL, emptySet())) for (waits in listOf(false, true)) {
            val what = "waited $waits, ${if (features.isEmpty()) "server before 1.49" else "server of today"}"
            begin(features = features)
            val phone = Phone().open()
            val id = phone.row(morning).id
            isDown = waits
            // Long enough ago that the page may be behind.
            now = now.plusSeconds(600)
            if (waits) assertEquals(what, WriteOutcome.Queued, phone.delete(id, morning))
            isDown = false
            doses.takenElsewhere(morning, now)
            val before = doses.at(morning)
            if (waits) {
                phone.sendWhatWaits()
                assertEquals("$what: told", listOf(OutboxKind.deleteIntake.rawValue), phone.givenUp.map { it.kind })
            } else {
                val refused = phone.delete(id, morning) as WriteOutcome.Failed
                assertTrue("$what: told ${refused.error}", IntakeUndoPrecondition.isChangedSinceSeen(refused.error))
            }
            assertEquals("$what: the dose stands", before, doses.at(morning))
        }
    }

    @Test
    fun `an entry nobody changed is deleted, also when a job of the server touched it`() = onMain {
        doses.takenElsewhere(morning, morning)
        val phone = Phone().open()
        val id = phone.row(morning).id
        doses.touched(id)
        assertEquals(WriteOutcome.Success, phone.delete(id, morning))
        assertTrue(doses.rows.first { it.id == id }.deleted)
        assertEquals("pending", phone.shows(morning))
    }

    @Test
    fun `undo opens the dose again, on the server as on the page`() = onMain {
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) for (waits in listOf(false, true)) {
            begin()
            val phone = Phone().open()
            isDown = waits
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, status, now)
            assertNotNull("$status", phone.undo.current)
            phone.undo.performUndo()
            assertEquals("$status, waited $waits", "pending", phone.shows(morning))
            isDown = false
            // An answer that never came is asked for once more when the server must be through with the write.
            repeat(2) { phone.sendWhatWaits() }
            assertFalse("$status, waited $waits", checkNotNull(doses.at(morning)).holdsAnswer)
            assertEquals("$status, waited $waits", "pending", phone.shows(morning))
            assertFalse(phone.ledger.contains("med-1", morning))
            assertEquals(emptyList<OutboxKind>(), phone.waiting())
            assertEquals(emptyList<OutboxDiscardNotice>(), phone.givenUp)
        }
    }

    /** iOS takes the row out of its queue and is content; the dose then stands on the server and is open on the phone. */
    @Test
    fun `a dose that arrived without an answer is found by its key when it is taken back`() = onMain {
        for (id in listOf("a row", "a placeholder")) for (isDownAfterwards in listOf(false, true)) {
            begin()
            val phone = Phone().open()
            losesAnswers = true
            val target = if (id == "a row") phone.row(morning).id else MedicationIntake.synthesizedPlaceholderID("med-1", morning)
            assertEquals(WriteOutcome.Queued, phone.store.markIntakeQuickUndoable(target, IntakeStatus.taken, now))
            assertTrue("it arrived", doses.at(morning)?.holdsTake == true)
            losesAnswers = false
            isDown = isDownAfterwards
            phone.undo.performUndo()
            assertEquals("$id, down $isDownAfterwards: at once", "pending", phone.row(morning).status.rawValue)
            isDown = false
            phone.sendWhatWaits()
            assertFalse("$id, down $isDownAfterwards", checkNotNull(doses.at(morning)).holdsAnswer)
            assertEquals("$id, down $isDownAfterwards", "pending", phone.shows(morning))
            assertEquals(emptyList<OutboxKind>(), phone.waiting())
        }
    }

    /** A correction by the id of the row keeps the key the dose went out under. */
    @Test
    fun `an undo that only knows its key leaves a dose alone that somebody corrected since`() = onMain {
        for (target in listOf("a row", "a placeholder")) for (isDownAfterwards in listOf(false, true)) {
            val what = "$target, down $isDownAfterwards"
            begin()
            val phone = Phone().open()
            losesAnswers = true
            val id = if (target == "a row") phone.row(morning).id else MedicationIntake.synthesizedPlaceholderID("med-1", morning)
            phone.store.markIntakeQuickUndoable(id, IntakeStatus.taken, now)
            losesAnswers = false
            val corrected = morning.plusSeconds(300)
            fun correct() = doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = corrected)
            if (!isDownAfterwards) correct()
            isDown = isDownAfterwards
            phone.undo.performUndo()
            if (isDownAfterwards) correct()
            isDown = false
            repeat(2) { phone.sendWhatWaits() }
            assertEquals("$what: the dose stands", corrected, doses.at(morning)?.takenAt)
            assertTrue("$what: no delete went out", server.asked.none { it.startsWith("DELETE") })
            assertEquals("$what: and shown", "taken $corrected", phone.shows(morning))
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    /** The first send raised the version, so the second one names an old one. That is no refusal. */
    @Test
    fun `an undo whose own answer was lost is not told as refused`() = onMain {
        for (target in listOf("a row", "a placeholder", "an entry of the history")) for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) {
            val what = "$target, $status"
            begin()
            val phone = Phone().open()
            val id = if (target == "a placeholder") MedicationIntake.synthesizedPlaceholderID("med-1", morning) else phone.row(morning).id
            phone.store.markIntakeQuickUndoable(id, status, now)
            phone.openHistory()
            val row = checkNotNull(doses.at(morning)).id
            losesAnswers = true
            if (target == "an entry of the history") phone.delete(row, morning) else phone.undo.performUndo()
            losesAnswers = false
            assertTrue("$what: it landed", doses.rows.first { it.id == row }.deleted)
            assertEquals("$what: and waits all the same", listOf(OutboxKind.deleteIntake), phone.waiting())
            phone.sendWhatWaits()
            assertEquals("$what: nobody is told of a failure", emptyList<OutboxDiscardNotice>(), phone.givenUp)
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: open", "pending", phone.shows(morning))
        }
    }

    @Test
    fun `undo is no conflict with a job of the server that touched the row`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        doses.touched(checkNotNull(doses.at(morning)).id)
        phone.undo.performUndo()
        assertEquals("pending", phone.shows(morning))
        assertFalse(checkNotNull(doses.at(morning)).holdsAnswer)
    }

    @Test
    fun `undo while the queue is sending the dose takes back that very dose`() = onMain {
        val phone = Phone().open()
        isDown = true
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        isDown = false
        now = now.plusSeconds(120)
        val arrived = CountDownLatch(1)
        val answered = CountDownLatch(1)
        whenAsked = {
            if (it.method == "POST") {
                arrived.countDown()
                answered.await()
            }
        }
        val pass = async { phone.replay.runOnce() }
        while (arrived.count > 0) delay(10)
        val undoing = async { phone.undo.performUndo() }
        delay(300)
        answered.countDown()
        pass.await()
        undoing.await()
        phone.sendWhatWaits()
        assertFalse(checkNotNull(doses.at(morning)).holdsAnswer)
        assertEquals("pending", phone.shows(morning))
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
    }

    @Test
    fun `undo leaves a dose alone that somebody has corrected since`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        val corrected = morning.plusSeconds(60)
        doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = corrected)
        phone.undo.performUndo()
        assertEquals("the dose stands", corrected, doses.at(morning)?.takenAt)
        assertEquals("told", IntakeUndoPrecondition.changedSinceSeenCode, (phone.store.error as? HLError.Server)?.code)
        assertEquals("not shown as open", IntakeStatus.taken, phone.row(morning).status)
    }

    @Test
    fun `a dose from a notification can be taken back, and stands when somebody has corrected it since`() = onMain {
        for (isCorrected in listOf(false, true)) {
            begin()
            val phone = Phone().open()
            val key = IdempotencyKey()
            val receipt = phone.repo.recordFromReminderReturningReceipt("med-1", morning, IntakeStatus.taken, takenAt = now, idempotencyKey = key)
            val binding = ExternalTakeLog.Binding.forCommit(error = null, receipt, idempotencyKey = key.raw)
            phone.external.record("med-1", morning, ExternalTakeLog.Source.notification, binding, takenAt = now, now = now)
            phone.store.load(force = true)
            phone.store.offerUndoForExternalTake(now)
            assertNotNull("offered", phone.undo.current)
            val corrected = morning.plusSeconds(60)
            if (isCorrected) doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = corrected)
            phone.undo.performUndo()
            assertEquals("corrected $isCorrected", isCorrected, checkNotNull(doses.at(morning)).holdsAnswer)
            if (isCorrected) assertEquals(corrected, doses.at(morning)?.takenAt) else assertEquals("pending", phone.shows(morning))
        }
    }

    @Test
    fun `nor does an undo that waited take the dose of somebody else`() = onMain {
        for (features in listOf(DoseServer.ALL, emptySet())) {
            val what = if (features.isEmpty()) "server before 1.49" else "server of today"
            begin(features = features)
            val phone = Phone().open()
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
            isDown = true
            phone.undo.performUndo()
            assertEquals("$what: open meanwhile", "pending", phone.shows(morning))
            isDown = false
            val other = now.plusSeconds(60)
            doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = other)
            phone.sendWhatWaits()
            assertEquals("$what: the dose stands", other, doses.at(morning)?.takenAt)
            assertEquals("$what: told", listOf(OutboxKind.deleteIntake.rawValue), phone.givenUp.map { it.kind })
            assertEquals("$what: and shown", "taken $other", phone.shows(morning))
        }
    }

    @Test
    fun `a skipped dose that was taken after all is skipped again by undo`() = onMain {
        doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = null, skipped = true)
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        assertTrue(doses.at(morning)?.holdsTake == true)
        phone.undo.performUndo()
        assertEquals("skipped", phone.shows(morning))
        assertTrue(doses.at(morning)?.skipped == true)
    }

    // MARK: - Undo restores what was there

    private enum class Way { answered, answerLost, neverSent, undoWaits }

    /** For a message: what was written, and how it was told. */
    private fun Phone.trace() = "\n" + server.requests.filter { it.method != "GET" }.joinToString("\n") { "${it.method} ${it.url.encodedPath}?${it.url.query} ${it.body?.utf8()}" } +
        "\nerror ${store.error}, given up $givenUp, told $told, server ${doses.rows}"

    /** What a dose says on the server, without what every write moves on. */
    private fun said(slot: Instant): List<Any?> = checkNotNull(doses.at(slot)).let { listOf(it.takenAt, it.skipped, it.snoozedUntil, it.scheduledFor) }

    @Test
    fun `a dose that said something says the same again after undo, whatever became of the answers`() = onMain {
        val changes = listOf(
            IntakeStatus.skipped to IntakeStatus.taken, IntakeStatus.snoozed to IntakeStatus.taken, IntakeStatus.snoozed to IntakeStatus.skipped,
        )
        for ((before, mark) in changes) for (way in Way.entries) {
            val what = "$before, $mark, $way"
            begin(features = DoseServer.NEXT)
            val until = now.plusSeconds(3600)
            if (before == IntakeStatus.skipped) doses.skippedElsewhere(morning) else doses.snoozedElsewhere(morning, until)
            val phone = Phone().open()
            val there = said(morning)
            val shown = phone.row(morning)
            assertEquals(what, before, shown.status)
            losesAnswers = way == Way.answerLost
            isDown = way == Way.neverSent
            phone.store.markIntakeQuickUndoable(shown.id, mark, now)
            assertEquals(what, mark, phone.row(morning).status)
            losesAnswers = false
            isDown = way == Way.neverSent || way == Way.undoWaits
            phone.undo.performUndo()
            val again = phone.row(morning)
            assertEquals("$what: at once${phone.trace()}", listOf(before, shown.snoozedUntil, shown.takenAt), listOf(again.status, again.snoozedUntil, again.takenAt))
            isDown = false
            repeat(2) { phone.sendWhatWaits() }
            assertEquals("$what: on the server", there, said(morning))
            assertEquals("$what: on the page", before.rawValue, phone.shows(morning))
            assertEquals("$what: the reminder comes when it would have", shown.snoozedUntil, phone.row(morning).snoozedUntil)
            assertEquals("$what: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: nothing was lost", emptyList<OutboxDiscardNotice>(), phone.givenUp)
        }
    }

    @Test
    fun `what somebody wrote since the mark stays, and nothing is written over it`() = onMain {
        for (way in listOf(Way.answered, Way.answerLost, Way.undoWaits)) {
            begin(features = DoseServer.NEXT)
            doses.skippedElsewhere(morning)
            val phone = Phone().open()
            losesAnswers = way == Way.answerLost
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
            losesAnswers = false
            val corrected = morning.plusSeconds(300)
            doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = corrected)
            isDown = way == Way.undoWaits
            phone.undo.performUndo()
            isDown = false
            if (way == Way.answered) assertEquals("told", IntakeUndoPrecondition.changedSinceSeenCode, (phone.store.error as? HLError.Server)?.code)
            repeat(2) { phone.sendWhatWaits() }
            assertEquals("$way: the dose stands", corrected, doses.at(morning)?.takenAt)
            assertEquals("$way: and shown", "taken $corrected", phone.shows(morning))
            assertEquals("$way", emptyList<OutboxKind>(), phone.waiting())
        }
    }

    @Test
    fun `a job of the server that touched the row does not stand in the way of an undo that restores`() = onMain {
        begin(features = DoseServer.NEXT)
        doses.skippedElsewhere(morning)
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        doses.touched(checkNotNull(doses.at(morning)).id)
        phone.undo.performUndo()
        assertEquals("skipped", phone.shows(morning))
        assertTrue(checkNotNull(doses.at(morning)).skipped)
    }

    @Test
    fun `a server that does not check the version is never told to write a row over`() = onMain {
        doses.skippedElsewhere(morning)
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        phone.undo.performUndo()
        assertEquals("skipped", phone.shows(morning))
        assertTrue("by its slot again", server.requests.none { it.method == "PUT" })
    }

    @Test
    fun `a dose whose undo waits is not sent again, not after a restart and not after days`() = onMain {
        for (hasLanded in listOf(true, false)) {
            now = start
            begin()
            val phone = Phone().open()
            if (hasLanded) losesAnswers = true else isDown = true
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
            val take = phone.world.outbox.snapshot().single()
            losesAnswers = false
            // The process ended after the undo was stored and before the dose was withdrawn.
            phone.world.outbox.enqueue(
                OutboxQueue.Operation(kind = OutboxKind.undoUnansweredIntake, payload = OutboxQueue.Payloads.encode(checkNotNull(take.intakeMark))),
            )
            isDown = false
            now = now.plusSeconds(2 * 24 * 3600)
            server.requests.clear()
            repeat(2) { phone.sendWhatWaits() }
            assertFalse("landed $hasLanded", checkNotNull(doses.at(morning)).holdsAnswer)
            assertTrue("landed $hasLanded: never again", server.requests.none { it.method == "POST" && it.url.encodedPath.endsWith("/bulk") })
            assertEquals("landed $hasLanded", emptyList<OutboxKind>(), phone.waiting())
        }
    }

    @Test
    fun `taken, taken back and taken again, the last word stands`() = onMain {
        for (losesTheFirst in listOf(true, false)) for (isDownAfterwards in listOf(true, false)) {
            val what = "lost $losesTheFirst, down $isDownAfterwards"
            begin()
            val phone = Phone().open()
            losesAnswers = losesTheFirst
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
            losesAnswers = false
            isDown = isDownAfterwards
            phone.undo.performUndo()
            now = now.plusSeconds(30)
            val second = now
            phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
            assertEquals("$what: shown", IntakeStatus.taken, phone.row(morning).status)
            isDown = false
            repeat(3) { phone.sendWhatWaits() }
            assertEquals("$what: one dose, the second one${phone.trace()}", second, doses.at(morning)?.takenAt)
            assertEquals("$what: nothing beside it", 1, doses.live.count { it.holdsTake })
            assertEquals("$what: shown", "taken $second", phone.shows(morning))
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    /** While a write waits the page shows what was asked for. A write that ends otherwise must not leave a taken dose standing as open. */
    @Test
    fun `a write that waited and ends other than asked shows the day of the server, read once`() = onMain {
        for (write in listOf("skip", "delete", "undo")) {
            begin()
            if (write == "delete") doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = morning)
            val phone = Phone().open()
            phone.replay.setDosesSettledNotifier { withContext(Dispatchers.Main) { phone.store.readTodayAfterOutbox() } }
            val id = phone.row(morning).id
            if (write == "undo") phone.store.markIntakeQuickUndoable(id, IntakeStatus.taken, now)
            isDown = true
            when (write) {
                "skip" -> phone.store.markIntakeQuick(id, IntakeStatus.skipped, now)
                "delete" -> phone.delete(id, morning)
                else -> phone.undo.performUndo()
            }
            phone.replay.runOnce()
            assertEquals("$write: it still waits, so nothing is read", 0, phone.store.dosesSettledByOutbox)
            val theirs = now.minusSeconds(60)
            doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = theirs)
            isDown = false
            now = now.plusSeconds(120)
            repeat(2) { phone.replay.runOnce() }
            assertEquals("$write: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$write: read once", 1, phone.store.dosesSettledByOutbox)
            assertEquals("$write: never open", "taken $theirs", phone.shows(morning))
        }
    }

    @Test
    fun `a dose called skipped on purpose waits with the version it was seen in, and leaves another one alone`() = onMain {
        for (isChanged in listOf(false, true)) {
            begin(features = DoseServer.NEXT)
            doses.takenElsewhere(morning, morning.plusSeconds(600))
            val phone = Phone().open()
            isDown = true
            assertEquals(WriteOutcome.Queued, phone.mark(phone.row(morning).id, IntakeStatus.skipped, morning))
            assertEquals("skipped", phone.shows(morning))
            isDown = false
            val other = morning.plusSeconds(900)
            if (isChanged) doses.changedElsewhere(checkNotNull(doses.at(morning)).id, takenAt = other)
            phone.sendWhatWaits()
            if (isChanged) {
                assertEquals("the dose stands", other, doses.at(morning)?.takenAt)
                assertEquals("and shown", "taken $other", phone.shows(morning))
                assertTrue("told", phone.told.isNotEmpty() || phone.givenUp.isNotEmpty())
            } else {
                assertTrue(checkNotNull(doses.at(morning)).skipped)
                assertEquals("skipped", phone.shows(morning))
            }
            assertEquals(emptyList<OutboxKind>(), phone.waiting())
        }
    }

    // MARK: - Two phones

    @Test
    fun `two phones, one dose`() = onMain {
        val kitchen = Phone().open()
        val bedroom = Phone().open()
        isDown = true
        kitchen.store.markIntakeQuickUndoable(kitchen.row(morning).id, IntakeStatus.taken, now)
        isDown = false
        now = now.plusSeconds(900)
        val second = now
        assertEquals(WriteOutcome.Success, bedroom.store.markIntakeQuickUndoable(bedroom.row(morning).id, IntakeStatus.taken, now))
        kitchen.sendWhatWaits()
        assertEquals("the first that arrived counts", second, doses.at(morning)?.takenAt)
        assertEquals("and the other phone hears of it", listOf(second), kitchen.told.map { it.takenAt })
        assertEquals("taken $second", kitchen.shows(morning))

        // Its undo has nothing to take back any more, and must not take the dose of the other one.
        kitchen.undo.performUndo()
        kitchen.settle()
        assertTrue("the dose of the bedroom stands", doses.at(morning)?.holdsTake == true)
        assertEquals("taken $second", bedroom.shows(morning))
    }

    @Test
    fun `a dose that was taken wins over a skip from another phone, whichever arrives first`() = onMain {
        for (skipFirst in listOf(true, false)) {
            begin()
            val taker = Phone().open()
            val skipper = Phone().open()
            isDown = true
            val tapped = now
            taker.store.markIntakeQuick(taker.row(morning).id, IntakeStatus.taken, now)
            skipper.store.markIntakeQuick(skipper.row(morning).id, IntakeStatus.skipped, now)
            isDown = false
            for (phone in if (skipFirst) listOf(skipper, taker) else listOf(taker, skipper)) phone.sendWhatWaits()
            assertEquals("skip first $skipFirst", tapped, doses.at(morning)?.takenAt)
            assertEquals("skip first $skipFirst", if (skipFirst) 0 else 1, skipper.told.size)
        }
    }

    // MARK: - 4: one tap, one dose

    @Test
    fun `a double tap on a card does not take the dose of the evening too`() = onMain {
        val phone = Phone().open()
        suspend fun tap() {
            val open = phone.store.todayIntakes.filter { it.status == IntakeStatus.pending }
            val dose = open.filter { it.scheduledAt <= now }.maxByOrNull { it.scheduledAt } ?: open.minBy { it.scheduledAt }
            phone.store.markIntakeQuickUndoable(dose.id, IntakeStatus.taken, now)
        }
        tap()
        now = now.plusMillis(300)
        tap()
        assertEquals(1, server.requests.count { it.method == "POST" })
        assertEquals(listOf(true, false, false), listOf(morning, noon, evening).map { doses.at(it)?.holdsTake })
        // The next one, meant as such.
        now = noon
        tap()
        assertEquals(listOf(true, true, false), listOf(morning, noon, evening).map { doses.at(it)?.holdsTake })
    }

    @Test
    fun `another button right after the first is a tap of its own`() = onMain {
        val phone = Phone().open()
        assertEquals(WriteOutcome.Success, phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now))
        now = now.plusMillis(300)
        assertEquals(WriteOutcome.Success, phone.store.markIntakeQuickUndoable(phone.row(noon).id, IntakeStatus.skipped, now))
        assertTrue(doses.at(morning)?.holdsTake == true)
        assertTrue("not dropped with a success", doses.at(noon)?.skipped == true)
    }

    @Test
    fun `two taps for one taken as needed are one dose, and a later one is another`() = onMain {
        begin(slots = emptyList())
        val phone = Phone().open()
        suspend fun tap() = phone.store.markIntakeQuickUndoable(MedicationIntake.synthesizedPlaceholderID("med-1", now), IntakeStatus.taken, now)
        assertEquals(WriteOutcome.Success, tap())
        now = now.plusSeconds(20)
        val again = tap()
        val refusal = (again as WriteOutcome.Failed).error as HLError.Server
        assertEquals("told, not dropped", MedicationAlreadyTaken.errorCode, refusal.code)
        assertEquals("of this phone, so no source", MedicationAlreadyTaken(takenAt = start, source = null).message, refusal.message)
        assertEquals(1, doses.live.size)
        now = now.plusSeconds(60)
        assertEquals(WriteOutcome.Success, tap())
        assertEquals(2, doses.live.size)
    }

    /** The sheet sends each tap, and a queue outlives the process: the server tells two taps from two doses. */
    @Test
    fun `two taps without a slot that waited are one dose within a minute, and nothing is left over`() = onMain {
        for (way in listOf("a card", "the sheet", "a card and the sheet")) for (apart in listOf(0L, 20L, 59L, 60L, 1800L)) for (hours in listOf(0L, 13L)) {
            val what = "$way, $apart s apart, $hours hours without a connection"
            now = start
            begin(slots = emptyList())
            val phone = Phone().open()
            suspend fun card() = phone.store.markIntakeQuickUndoable(MedicationIntake.synthesizedPlaceholderID("med-1", now), IntakeStatus.taken, now)
            suspend fun sheet() = phone.store.logIntakeFree("med-1", takenAt = now, skipped = false)
            isDown = true
            if (way == "the sheet") sheet() else card()
            now = now.plusSeconds(apart)
            if (way == "a card") card() else sheet()
            val waiting = phone.waiting().size
            assertEquals("$what: a card knows its own double tap", if (way == "a card" && apart < 60) 1 else 2, waiting)
            isDown = false
            // After a night the phone looks at the history before it sends.
            now = now.plusSeconds(hours * 3600)
            phone.sendWhatWaits()
            assertEquals(what, if (apart < 60) 1 else 2, doses.live.size)
            assertEquals("$what: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: nothing failed", emptyList<OutboxDiscardNotice>(), phone.givenUp)
            assertEquals("$what: told once", waiting - doses.live.size, phone.told.size)
            phone.settle()
            if (hours == 0L) assertEquals("$what: the page shows them", doses.live.size, phone.store.todayIntakes.count { it.status == IntakeStatus.taken })
        }
    }

    /**
     * Without a connection the form knows no dose of the day and leaves the slot to the server. That one finds the dose
     * somebody else took, answers with its time and stores nothing.
     */
    @Test
    fun `a dose the server took for another one waits for the word of the person`() = onMain {
        val entered = morning.plusSeconds(45 * 60)
        for (answer in listOf("another one", "the same")) for (hours in listOf(0L, 13L)) {
            val what = "$answer, $hours hours without a connection"
            now = entered
            begin()
            val phone = Phone().open()
            doses.takenElsewhere(morning, morning.plusSeconds(120))
            isDown = true
            assertEquals(what, WriteOutcome.Queued, phone.store.logIntakeFree("med-1", takenAt = entered, skipped = false))
            suspend fun quiet(moment: String) = assertEquals("$what: nothing asks for the morning $moment", "taken $entered", phone.shows(morning))
            quiet("while it waits")
            now = now.plusSeconds(hours * 3600)
            isDown = false
            phone.sendWhatWaits()
            suspend fun isAsked(moment: String) {
                assertEquals("$what: a question $moment", listOf(OutboxHoldReason.TakenSince), phone.world.outbox.unsentEntries().map { it.reason })
                assertEquals("$what: nobody is told it is done", 0, phone.told.size + phone.givenUp.size)
                assertEquals(what, 1, doses.live.count { it.holdsTake })
            }
            isAsked("after the answer")
            // The file of the notes may be older than the queue.
            phone.ledger.settleOwnWrite(writeKey = phone.world.outbox.snapshot().single().idempotencyKey, landed = false)
            phone.repo.reconcileOwnDoseNotes("hermetic-user")
            assertEquals("$what: after a restart too", listOf(morning to true), phone.ledger.read().filter { it.isAwaitingUpload }.map { it.slotAt to it.wasTaken })
            phone.sendWhatWaits()
            isAsked("and it stays one")

            val id = phone.world.outbox.snapshot().single().id
            if (answer == "the same") {
                phone.replay.discardUnsent(id)
            } else {
                isDown = true
                phone.replay.resendUnsent(listOf(id), isConfirmed = true)
                assertEquals("$what: the word is kept without a connection", 1, phone.waiting().size)
                isDown = false
                losesAnswers = true
                phone.sendWhatWaits()
                losesAnswers = false
                repeat(2) { phone.sendWhatWaits() }
            }
            val times = listOfNotNull(morning.plusSeconds(120), entered.takeIf { answer != "the same" })
            assertEquals(what, times, doses.live.filter { it.holdsTake }.mapNotNull { it.takenAt }.sorted())
            assertEquals("$what: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals(what, 0, phone.told.size + phone.givenUp.size)
        }
    }

    /** The dose of the morning stood on the page when the second one was entered. */
    @Test
    fun `beside a dose of this phone it is another one without a question`() = onMain {
        val phone = Phone().open()
        now = morning
        isDown = true
        phone.store.markIntakeQuickUndoable(phone.row(morning).id, IntakeStatus.taken, now)
        val later = morning.plusSeconds(45 * 60)
        now = later
        phone.store.logIntakeFree("med-1", takenAt = later, skipped = false)
        isDown = false
        phone.sendWhatWaits()
        assertEquals(listOf(morning, later), doses.live.filter { it.holdsTake }.mapNotNull { it.takenAt }.sorted())
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
        assertEquals(0, phone.told.size + phone.givenUp.size)
    }

    /** 1.50.3 takes the dose of a plan every three days for the one before. Asked about that, "the same one" would drop a real dose. */
    @Test
    fun `a dose of days ago is never the same one, and nobody is asked`() = onMain {
        val phone = Phone().open()
        val last = now.minus(Duration.ofDays(3))
        instead = { request ->
            val body = request.body?.utf8().orEmpty()
            if (request.method != "POST" || "extraDose" in body) null else {
                Answer.data("""{"id":"row-0","medicationId":"med-1","scheduledFor":"$last","takenAt":"$last","skipped":false,"alreadyTaken":true,"slotInstant":"$last"}""")
            }
        }
        isDown = true
        phone.store.logIntakeFree("med-1", takenAt = start, skipped = false)
        isDown = false
        phone.sendWhatWaits()
        assertEquals(listOf(start), doses.live.filter { it.holdsTake }.mapNotNull { it.takenAt })
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
        assertEquals(0, phone.told.size + phone.givenUp.size)
    }

    @Test
    fun `an answer that is lost does not make a second dose`() = onMain {
        for ((name, way) in takes) {
            begin()
            val phone = Phone().open()
            losesAnswers = true
            assertNull(name, phone.way(morning))
            losesAnswers = false
            val once = doses.at(morning)
            repeat(3) { phone.sendWhatWaits() }
            assertEquals("$name: the same dose", once, doses.at(morning))
            assertEquals(name, 1, doses.live.count { it.holdsTake })
            assertEquals("$name: and nothing to complain about", 0, phone.told.size + phone.givenUp.size)
            assertEquals(emptyList<OutboxKind>(), phone.waiting())
        }
    }

    // MARK: - Ahead of its time

    @Test
    fun `a dose before its window counts for the slot that was tapped`() = onMain {
        begin(opens = Duration.ofMinutes(20))
        val phone = Phone().open()
        now = noon.minusSeconds(2400)
        assertEquals(WriteOutcome.Success, phone.store.markIntakeQuick(phone.row(noon).id, IntakeStatus.taken, now))
        assertEquals("else the server files an extra dose and noon is asked for again", now, doses.at(noon)?.takenAt)
    }

    @Test
    fun `far ahead it is an extra dose, and the evening stays open`() = onMain {
        val phone = Phone().open()
        phone.store.markIntakeQuickUndoable(phone.row(evening).id, IntakeStatus.taken, now)
        assertFalse(checkNotNull(doses.at(evening)).holdsTake)
        assertEquals("recorded all the same", start, doses.live.single { it.takenAt != null }.takenAt)
        assertEquals("pending", phone.shows(evening))
        phone.undo.performUndo()
        assertTrue("and can be taken back", doses.live.none { it.takenAt != null })
        assertEquals("pending", phone.shows(evening))
    }

    /** The server has the last word on which dose a take is, also when it comes hours after the tap. */
    @Test
    fun `a dose that waited and is filed as an extra one leaves the planned one open`() = onMain {
        for (name in listOf("a card", "a reminder")) {
            now = start
            begin()
            val phone = Phone().open()
            isDown = true
            assertNull(name, takes.getValue(name)(phone, morning))
            // What an open page does after an answer in the shade.
            phone.store.foldResolvedDoseLedger()
            assertEquals("$name: as long as it waits", "taken $start", phone.shows(morning))
            isDown = false
            var asked = 0
            instead = { request ->
                if (request.url.encodedPath != "/api/medications/intake/bulk") null else {
                    asked += 1
                    doses.takenBeside(start)
                    Answer.data("""{"processed":1,"entries":[{"index":0,"status":"inserted","id":"${doses.rows.last().id}","syncVersion":0,"slotInstant":null}]}""")
                }
            }
            phone.sendWhatWaits()
            assertEquals(name, 1, asked)
            assertEquals("$name: still asked for", "pending", phone.shows(morning))
            assertEquals("$name: recorded once", listOf(start), doses.live.mapNotNull { it.takenAt })
            assertEquals("$name: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$name: nothing to complain about", 0, phone.told.size + phone.givenUp.size)
        }
    }

    /** Three hours ahead both routes pin the dose to its slot. A server before 1.51 refuses that on a slot that is skipped or missed. */
    private val pinned = takes.filterKeys { it != "the history" }

    /** Skipped by the person, and booked as missed by the server. */
    private val skipping = mapOf<String, () -> Unit>("skipped" to { doses.skippedElsewhere(evening) }, "missed" to { doses.missed(evening) })

    @Test
    fun `skipped first and taken after all it is taken`() = onMain {
        for (replaces in listOf(false, true)) for ((kind, skip) in skipping) for ((name, way) in pinned) {
            val what = "$name, $kind, replaced by the server $replaces"
            begin()
            doses.replacesSkips = replaces
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            skip()
            assertNull(what, phone.way(evening))
            assertEquals(what, now, doses.at(evening)?.takenAt)
            assertEquals(what, 1, doses.live.count { it.takenAt != null })
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
            // A card shows it by itself. After the form, and for a dose without a row, the page reads the list again.
            if (name != "a card" && name != "a mark without an undo") phone.store.load(force = true)
            assertEquals(what, "taken $now", phone.shows(evening))
        }
    }

    /** The form calls a route of its own, and that one refuses the pin where the other says "already taken". It is the same answer. */
    @Test
    fun `a dose ahead of its time that somebody took already is told as taken, and nothing stays behind`() = onMain {
        for (waits in listOf(false, true)) for ((name, way) in pinned) {
            val what = "$name, waited $waits"
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            val earlier = now.minusSeconds(900)
            doses.takenElsewhere(evening, earlier)
            isDown = waits
            val told = phone.way(evening)
            if (waits) {
                assertNull("$what: it waits", told)
                isDown = false
                phone.sendWhatWaits()
                assertEquals("$what: told as taken", earlier, phone.told.single().takenAt)
                assertEquals("$what: not as given up", 0, phone.givenUp.size)
            } else {
                assertEquals("$what: told", MedicationAlreadyTaken.errorCode, (told as? HLError.Server)?.code)
            }
            assertEquals("$what: nothing is held back", 0, phone.world.outbox.deadLetteredOperations().size)
            assertEquals("$what: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$what: one dose", listOf(earlier), doses.live.mapNotNull { it.takenAt })
            phone.store.load(force = true)
            assertEquals("$what: shown", "taken $earlier", phone.shows(evening))
        }
    }

    /** The page knows of the skip, as after one tapped here. Up to an hour ahead the dose names its time, further ahead it pins it. */
    @Test
    fun `a skip the page shows makes no extra dose of an early one`() = onMain {
        for (replaces in listOf(false, true)) for (ahead in listOf(30L, 180L)) for (here in listOf(true, false)) for ((name, way) in pinned) {
            val what = "$name, $ahead minutes ahead, skipped ${if (here) "here" else "elsewhere"}, replaced by the server $replaces"
            begin()
            doses.replacesSkips = replaces
            val phone = Phone().open()
            now = evening.minus(Duration.ofMinutes(ahead + 1))
            if (here) assertNull(what, phone.run { checkNotNull(skips["a card"])(evening) }) else doses.skippedElsewhere(evening)
            phone.store.load(force = true)
            assertEquals(what, "skipped", phone.shows(evening))
            now = now.plusSeconds(60)
            assertNull(what, phone.way(evening))
            assertEquals(what, listOf(evening to now), doses.live.filter { it.takenAt != null }.map { it.scheduledFor to it.takenAt })
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
            phone.store.load(force = true)
            assertEquals(what, "taken $now", phone.shows(evening))
        }
    }

    /** What waits is an extra dose. The evening is still to come, on the page and for its reminder, which both go by the notes of the phone. */
    @Test
    fun `far ahead and without a connection the evening stays open, also after a restart`() = onMain {
        val far = pinned - "the form" + through("the form") { said { store.logIntakeFree("med-1", takenAt = now, skipped = false, extraDose = true) } }
        for ((name, way) in far) {
            begin()
            val phone = Phone().open()
            val taken = now
            isDown = true
            assertNull(name, phone.way(evening))
            assertEquals("$name: it waits", 1, phone.waiting().size)
            assertEquals(name, "pending", phone.shows(evening))
            assertFalse(name, phone.store.knownDoses().any { it.isSameSlot("med-1", evening) })
            isDown = false
            val next = phone.nextStart()
            assertEquals("$name, after a restart", "pending", next.shows(evening))
            assertFalse("$name, after a restart", next.store.knownDoses().any { it.isSameSlot("med-1", evening) })
            next.sendWhatWaits()
            assertFalse(name, checkNotNull(doses.at(evening)).holdsTake)
            assertEquals(name, taken, doses.live.single { it.takenAt != null }.takenAt)
            assertEquals("$name, sent", "pending", next.shows(evening))
        }
    }

    /** Somebody corrected the dose, so it stays. The list is not read again here: what it shows is what the phone knows by itself. */
    @Test
    fun `a refused undo of an early dose leaves the evening in the list`() = onMain {
        for ((ahead, shown) in listOf(8L to "pending", 3L to "taken")) for (name in listOf("a card", "a card for a dose without a row")) {
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(ahead))
            assertNull(name, takes.getValue(name)(phone, evening))
            phone.settle()
            doses.changedElsewhere(doses.live.single { it.takenAt != null }.id, takenAt = now.minusSeconds(300))
            instead = { if (it.method == "GET" && it.url.encodedPath != "/api/medications/med-1/intake") Answer(503) else null }
            phone.undo.performUndo()
            assertEquals("$name, $ahead h ahead: nothing waits", emptyList<OutboxKind>(), phone.waiting())
            assertEquals("$name, $ahead h ahead", shown, phone.shows(evening).substringBefore(' '))
            if (name == "a card") assertEquals("$ahead h ahead: once", 1, phone.store.todayIntakes.count { it.scheduledAt == evening })
            assertEquals("$name, $ahead h ahead: refused", 1, doses.live.count { it.takenAt != null })
        }
    }

    @Test
    fun `a dose that waited is not lost to a slot that was missed meanwhile`() = onMain {
        for ((kind, skip) in skipping) for ((name, way) in pinned) {
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            val taken = now
            isDown = true
            phone.way(evening)
            skip()
            isDown = false
            phone.sendWhatWaits()
            assertEquals("$name, $kind", taken, doses.at(evening)?.takenAt)
            assertEquals("$name, $kind", emptyList<OutboxKind>(), phone.waiting())
            assertTrue("$name, $kind: nobody was first", phone.told.isEmpty() && phone.givenUp.isEmpty())
        }
    }

    /** The app ended between the two: the skip is gone, and the dose has not gone out again. */
    @Test
    fun `after the delete the dose still goes out, also after a restart`() = onMain {
        for ((name, way) in pinned) {
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            val taken = now
            doses.skippedElsewhere(evening)
            whenAsked = { if (it.method == "DELETE") isDown = false else if (doses.at(evening)?.skipped != true && it.method == "POST") isDown = true }
            phone.way(evening)
            assertNull(name, doses.at(evening)?.takenAt)
            assertFalse(name, doses.at(evening)?.skipped == true)
            assertEquals("$name: it waits", 1, phone.waiting().size)

            whenAsked = {}
            isDown = false
            val restarted = OutboxReplayService(
                outbox = phone.world.outbox, medicationsRepo = phone.repository(phone.ledger), currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {},
            )
            now = now.plusSeconds(120)
            restarted.runOnce()
            assertEquals(name, taken, doses.at(evening)?.takenAt)
            assertEquals(name, 1, doses.live.count { it.takenAt != null })
            assertEquals(name, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    /**
     * The phone as the next start finds it: only what lay on the disk. The
     * notes are left out, as if the process had ended right after the row.
     */
    private suspend fun Phone.nextStart(): Phone {
        val stored = world.outbox.snapshot()
        return Phone().also { next ->
            stored.forEach { next.world.outbox.enqueue(it) }
            next.repo.reconcileOwnDoseNotes(owner = "hermetic-user")
            next.open()
        }
    }

    private val tapped = listOf("a card", "a card for a dose without a row", "a mark without an undo", "the form", "a reminder")

    /**
     * The app ends after a tap: before the server is asked whether somebody was
     * first, while it is, before the dose is sent and after, without the answer.
     * Each time the dose lies on the disk and is sent once, with the time of the tap.
     */
    @Test
    fun `a tap is on the disk before anything else, and goes out once after the app has ended`() = onMain {
        val asks = { it: RecordedRequest -> it.method == "GET" && it.url.encodedPath == "/api/medications/med-1/intake" }
        val sends = { it: RecordedRequest -> it.method == "POST" }
        // The look and the send are all a tap asks of the server. The page may still ask for the figures of its cards.
        val ofTheTap = { it: RecordedRequest -> asks(it) || it.method != "GET" }
        val old = mapOf("before the first answer" to { End(before = ofTheTap) }, "before the look" to { End(before = asks) }, "during the look" to { End(after = asks) }, "before the send" to { End(before = sends) }, "without the answer" to { End(after = sends) })
        for ((features, ends) in listOf(emptySet<String>() to old, DoseServer.ALL to old - "before the look" - "during the look")) for (name in tapped) for ((moment, make) in ends) {
            val what = "$name, $moment, server of today ${features.isNotEmpty()}"
            now = start
            begin(features = features)
            times = listOf("08:00", "12:00", "20:00")
            val phone = Phone().open()
            // What the page still asks for is none of the tap.
            phone.settle()
            // The list on the page is old.
            now = now.plusSeconds(600)
            val tap = now
            val here = make()
            here.onDisk = { phone.waiting() }
            end = here
            val job = launch { runCatching { takes.getValue(name)(phone, morning) } }
            assertTrue("$what: never got there", withContext(Dispatchers.IO) { here.reached.await(10, TimeUnit.SECONDS) })
            assertEquals("$what: stored before ${here.held}", 1, here.stored.size)
            end = null

            now = now.plusSeconds(300)
            val next = phone.nextStart()
            val shown = next.store.todayIntakes.first { it.scheduledAt == morning }.status
            assertEquals("$what: nobody is asked to take it again", IntakeStatus.taken, shown)
            repeat(2) { next.sendWhatWaits() }
            assertEquals("$what: one dose", 1, doses.live.count { it.holdsTake })
            val dose = checkNotNull(doses.at(morning)) { what }
            assertTrue("$what: on its slot", dose.holdsTake)
            if (features.isNotEmpty()) assertEquals("$what: when it was tapped", tap, dose.takenAt)
            assertEquals(what, emptyList<OutboxKind>(), next.waiting())
            assertEquals(what, emptyList<OutboxDiscardNotice>(), next.givenUp)
            // First the app is gone. Let go before that, its client sends the dose once more, and the next case finds it on its server.
            job.cancelAndJoin()
            here.letGo()
        }
    }

    /** Refused after the next start, when nobody looks at the button any more: it stays on the phone among the entries that were not sent. */
    @Test
    fun `a tap the server will not take after the next start is kept and told`() = onMain {
        val here = End(before = { it.method == "POST" })
        val phone = Phone().open()
        end = here
        val job = launch { runCatching { takes.getValue("a card")(phone, morning) } }
        assertTrue(withContext(Dispatchers.IO) { here.reached.await(10, TimeUnit.SECONDS) })
        end = null
        instead = { if (it.method == "POST") Answer(404, """{"data":null,"error":"Medication not found"}""") else null }
        now = now.plusSeconds(300)
        val next = phone.nextStart()
        next.sendWhatWaits()
        assertEquals("nothing was written", 0, doses.live.count { it.holdsTake })
        assertEquals("told", 1, next.givenUp.size)
        val kept = next.world.outbox.deadLetteredOperations().single()
        assertEquals(OutboxKind.takeMedication, kept.kind)
        assertTrue("with a reason", !kept.lastError.isNullOrBlank())
        job.cancelAndJoin()
        here.letGo()
    }

    /** "Take all": the last dose does not wait for the answer to the first. */
    @Test
    fun `all doses taken at once are on the disk before the first answer`() = onMain {
        now = noon
        val here = End(before = { it.method == "POST" })
        val phone = Phone().open()
        end = here
        val marks = async { phone.store.markAllDueQuick(listOf(phone.row(morning).id, phone.row(noon).id), now) }
        assertTrue(withContext(Dispatchers.IO) { here.reached.await(10, TimeUnit.SECONDS) })
        withTimeoutOrNull(2_000) { while (phone.waiting().size < 2) delay(20) }
        assertEquals(2, phone.waiting().size)
        end = null
        val next = phone.nextStart()
        repeat(2) { next.sendWhatWaits() }
        assertEquals(listOf(morning, noon), listOf(morning, noon).filter { doses.at(it)?.holdsTake == true })
        assertEquals(2, doses.live.count { it.holdsTake })
        here.letGo()
        marks.await()
    }

    /** Three days without a connection, and the app ended in between: the dose stays known, and goes out once, at its own time. */
    @Test
    fun `a dose that waited for days is still known and is sent once`() = onMain {
        for (isExtra in listOf(false, true)) {
            val what = "extra $isExtra"
            now = start
            begin()
            val phone = Phone().open()
            isDown = true
            val taken = now
            val outcome = if (isExtra) {
                phone.store.logIntakeFree("med-1", takenAt = taken, skipped = false, extraDose = true)
            } else {
                phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, taken)
            }
            assertEquals(what, WriteOutcome.Queued, outcome)

            now = now.plus(Duration.ofDays(3))
            // Something else is noted, which clears the old notes away.
            phone.ledger.record(ResolvedDose("med-2", slotAt = now, takenAt = now), now = now)
            assertEquals("kept, $what", listOf(taken), phone.ledger.notes().filter { it.medicationId == "med-1" }.map { it.takenAt })
            val repo = phone.repository(phone.ledger)
            repo.reconcileOwnDoseNotes(owner = "hermetic-user")
            assertEquals(what, listOf(taken), phone.ledger.notes().filter { it.medicationId == "med-1" }.map { it.takenAt })
            val store = phone.pages(repo, phone.ledger)
            store.load(force = true)
            assertTrue("$what: the page knows it", store.settledDoses().any { it.medicationId == "med-1" && it.takenAt == taken && it.isExtra == isExtra })

            isDown = false
            val replay = OutboxReplayService(outbox = phone.world.outbox, medicationsRepo = repo, currentUserProvider = { "hermetic-user" }, clock = { now }, pause = {})
            repeat(2) { replay.runOnce() }
            assertEquals(what, listOf(taken), doses.live.mapNotNull { it.takenAt })
            assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
        }
    }

    @Test
    fun `a skip that cannot be deleted keeps the dose waiting`() = onMain {
        for ((name, way) in pinned) {
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            val taken = now
            doses.skippedElsewhere(evening)
            whenAsked = { if (it.method == "DELETE") isDown = true }
            phone.way(evening)
            assertTrue(name, doses.at(evening)?.skipped == true)
            assertEquals("$name: it waits", 1, phone.waiting().size)
            whenAsked = {}
            isDown = false
            phone.sendWhatWaits()
            assertEquals(name, taken, doses.at(evening)?.takenAt)
        }
    }

    /** Between the reading and the delete somebody takes the dose: that one stands, and it is said. */
    @Test
    fun `a dose taken elsewhere just before the delete stands`() = onMain {
        for ((name, way) in pinned) {
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            val earlier = now.minusSeconds(600)
            doses.skippedElsewhere(evening)
            whenAsked = { if (it.method == "DELETE") doses.at(evening)?.takeIf { row -> row.skipped }?.let { row -> doses.changedElsewhere(row.id, takenAt = earlier) } }
            phone.way(evening)
            assertEquals(name, earlier, doses.at(evening)?.takenAt)
            assertEquals("$name: it waits", 1, phone.waiting().size)
            whenAsked = {}
            phone.sendWhatWaits()
            assertEquals(name, earlier, doses.at(evening)?.takenAt)
            assertEquals(name, 1, doses.live.count { it.takenAt != null })
            assertEquals(name, listOf(earlier), phone.told.map { it.takenAt })
        }
    }

    /** The way is free, and the server says no for another reason. Sent again and again nobody would hear of it for a week. */
    @Test
    fun `a final no after the skip is gone is told at once`() = onMain {
        for (waits in listOf(false, true)) for ((name, way) in pinned) {
            val what = "$name, waited $waits"
            begin()
            val phone = Phone().open()
            now = evening.minus(Duration.ofHours(3))
            if (waits) {
                isDown = true
                assertNull(what, phone.way(evening))
                isDown = false
            }
            doses.skippedElsewhere(evening)
            instead = { if (it.method == "POST" && doses.at(evening)?.skipped != true) Answer(400, """{"data":null,"error":"no"}""") else null }
            if (waits) {
                phone.sendWhatWaits()
                assertEquals("$what: told", 1, phone.givenUp.size)
            } else {
                assertEquals("$what: told", 400, (phone.way(evening) as? HLError.Server)?.status)
            }
            assertEquals("$what: nothing waits", emptyList<OutboxKind>(), phone.waiting())
        }
    }

    // MARK: - 5: what waits is not open

    @Test
    fun `while the request is under way the dose counts as taken`() = onMain {
        val phone = Phone().open()
        val noted = mutableListOf<Boolean>()
        whenAsked = { if (it.method == "POST") noted += phone.ledger.contains("med-1", morning) }
        phone.store.logIntakeFree("med-1", takenAt = now, skipped = false, scheduledFor = morning)
        phone.repo.recordFromReminder("med-1", noon, IntakeStatus.taken, takenAt = noon)
        assertEquals("for the reminders and for every page", listOf(true), noted.distinct())
    }

    /** The form takes the planned time as it stands, or another one. */
    @Test
    fun `a dose entered in the form without a connection is no longer offered`() = onMain {
        for (takenAt in listOf(morning, morning.plusSeconds(300))) {
            begin()
            val phone = Phone().open()
            assertEquals(morning, phone.store.tapDose(phone.store.medications.single(), now).recorded?.scheduledAt)
            isDown = true
            assertEquals(WriteOutcome.Queued, phone.store.logIntakeFree("med-1", takenAt = takenAt, skipped = false, scheduledFor = morning))
            assertEquals("$takenAt", IntakeStatus.taken, phone.store.derivedTodayIntakes.first { it.scheduledAt == morning }.status)
            assertNotEquals("$takenAt", morning, phone.store.tapDose(phone.store.medications.single(), now).named?.scheduledAt)
        }
    }

    /** A server before 1.51 is told a late dose of such a plan as an extra one. */
    @Test
    fun `neither is the dose of a plan counted from the last one`() = onMain {
        begin(slots = listOf(morning))
        instead = {
            if (it.url.encodedPath != "/api/medications") null
            else Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"nextDueAt":"$morning","schedules":[{"windowStart":"08:00","timesOfDay":["08:00"],"rollingIntervalDays":3}]}]""")
        }
        val phone = Phone().open()
        assertEquals(morning, phone.store.tapDose(phone.store.medications.single(), now).recorded?.scheduledAt)
        isDown = true
        assertEquals(WriteOutcome.Queued, phone.store.logIntakeFree("med-1", takenAt = now, skipped = false, extraDose = true))
        assertNotEquals(morning, phone.store.tapDose(phone.store.medications.single(), now).named?.scheduledAt)
    }

    /** What every page says of the morning: the day, the button, the next dose, the history in both kinds, and what the form would file another dose under. */
    private suspend fun Phone.offersTheMorning(): List<String> {
        val medication = store.medications.single()
        val (isBack, before) = isDown to instead
        // Asked with a connection, as after a request that failed once: the server still lists the slot as open.
        isDown = false
        val form = store.daySlots("med-1", now).orEmpty().any { it.instant == morning }
        isDown = isBack
        instead = before
        return buildList {
            if (store.derivedTodayIntakes.any { it.scheduledAt == morning && !it.isSettled }) add("the day")
            if (store.tapDose(medication, now).named?.scheduledAt == morning) add("the button")
            if (store.settlingNextDose(listOf(medication), now = now).single().nextDueAt == morning) add("the next dose")
            if ((store.todayState as? MedicationTodayState.Confirmed)?.count?.openMedicationIds?.isNotEmpty() == true) add("the count")
            if (store.withWaitingDoses(ledgerRead, medication).rows.any { it.at == morning && it.intake?.takenAt == null }) add("the history")
            if (store.withWaitingDoses(eventsRead, medication).any { it.scheduledFor == morning && it.takenAt == null }) add("the intakes")
            if (form) add("the form")
        }
    }

    private lateinit var ledgerRead: MedicationDoseHistoryEnvelope
    private lateinit var eventsRead: List<PaginatedIntakeEvent>

    /**
     * A dose entered in the form without a connection counts as taken on every page, also after a list that could not be
     * read and a restart. Deleted from the history it is open again everywhere, and never sent.
     */
    @Test
    fun `a dose that waits counts as taken on every page until it is taken back`() = onMain {
        val daily = """{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"nextDueAt":"$morning","schedules":[{"windowStart":"08:00","timesOfDay":["08:00"]}]}"""
        val rolling = daily.replace("]}]}", """],"rollingIntervalDays":3}]}""")
        val both = rolling.replace("}]}", """},{"windowStart":"20:00","timesOfDay":["20:00"]}]}""")
        val cases = listOf(Triple("daily", daily, false), Triple("counted from the last dose", rolling, false), Triple("the same before 1.51", rolling, true), Triple("beside a daily one before 1.51", both, true))
        for ((name, plan, isExtra) in cases) {
            // On no slot and beside another plan only the planned minute says which dose it was.
            for (takenAt in listOfNotNull(morning, morning.plusSeconds(300).takeIf { plan != both })) {
                val what = "$name, $takenAt"
                begin(slots = listOf(morning))
                instead = { if (it.url.encodedPath == "/api/medications") Answer.data("[$plan]") else null }
                val phone = Phone().open()
                ledgerRead = phone.repo.doseHistory(medicationID = "med-1", now = now)
                eventsRead = phone.repo.intakeHistory(medicationID = "med-1", limit = 30).events
                val open = phone.offersTheMorning()
                assertTrue("$what: open before, or nothing is shown by this: $open", open.containsAll(listOf("the day", "the button", "the next dose", "the history", "the form")))

                isDown = true
                assertEquals(what, WriteOutcome.Queued, phone.store.logIntakeFree("med-1", takenAt = takenAt, skipped = false, scheduledFor = morning.takeUnless { isExtra }, extraDose = isExtra))
                assertEquals("$what: entered", emptyList<String>(), phone.offersTheMorning())
                phone.store.load(force = true)
                assertEquals("$what: read again in vain", emptyList<String>(), phone.offersTheMorning())

                val ledger = ResolvedDoseLedger(folder.root.resolve("${UUID.randomUUID()}.json"))
                phone.repository(ledger).let { repo ->
                    repo.reconcileOwnDoseNotes(owner = "hermetic-user")
                    val restarted = phone.pages(repo, ledger)
                    isDown = false
                    restarted.load(force = true)
                    isDown = true
                    val said = restarted.derivedTodayIntakes.filter { it.scheduledAt == morning && !it.isSettled }
                    assertEquals("$what: after a restart", emptyList<MedicationIntake>(), said)
                    assertNotEquals("$what: after a restart", morning, restarted.tapDose(restarted.medications.single(), now).named?.scheduledAt)
                }

                val row = phone.store.withWaitingDoses(ledgerRead, phone.store.medications.single()).rows.single { it.waits }
                val intake = checkNotNull(row.intake)
                assertEquals("$what: the time it was entered with", takenAt, intake.takenAt)
                phone.store.deleteIntake("med-1", checkNotNull(intake.id), SeenIntake.shown(intake), slotAt = intake.scheduledFor)
                assertEquals("$what: taken back, open as before", open, phone.offersTheMorning())
                isDown = false
                repeat(2) { phone.sendWhatWaits() }
                assertFalse("$what: and never sent", doses.live.any { it.holdsTake })
                assertEquals(what, emptyList<OutboxKind>(), phone.waiting())
            }
        }
    }

    /** The amount is text all the way, so no language makes another number of it. What is a number goes out with a point. */
    @Test
    fun `an amount typed with a comma is the same amount in every language`() = onMain {
        val before = Locale.getDefault()
        try {
            for ((tag, shown) in listOf("de-DE" to "2,5", "tr-TR" to "2,5", "en-US" to "2.5")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                for (waits in listOf(false, true)) {
                    begin()
                    val phone = Phone().open()
                    val write = IntakeFormWrite(IntakeSlotAttribution.Unresolved, morning, skipped = false, dose = "2,5 mg", configuredDose = "10 mg")
                    isDown = waits
                    phone.store.logIntakeFree("med-1", takenAt = morning, skipped = false, scheduledFor = morning, doseTaken = write.doseTaken)
                    isDown = false
                    if (waits) repeat(2) { phone.sendWhatWaits() }
                    val sent = server.requests.last { it.method == "POST" && "doseTaken" in it.body?.utf8().orEmpty() }.body!!.utf8()
                    assertTrue("$tag, waits $waits: $sent", "\"doseTaken\":\"2,5 mg\"" in sent)
                    assertTrue("$tag, waits $waits: $sent", "2026-12-23T07:00:00" in sent)
                }
                for (typed in listOf("2,5", "2.5")) assertEquals("$tag, $typed", 2.5, LocaleDecimalParser.parse(typed))
                assertEquals(tag, shown, RecordedNumber.entryText(2.5))
                assertEquals(tag, "2.5", hlJson.encodeToString(LocaleDecimalParser.parse(shown)))
                assertEquals("$tag, the supply", shown, MedicationInventorySection.doseString(2.5, unitsPerDose = 1.0))
                // The app has no Turkish texts, so the amount stands beside an English word there.
                val beside = if (tag == "de-DE") "2,5" else "2.5"
                for (stored in listOf("2,5 tablets", "2.5 tablets")) assertTrue("$tag, $stored", MedicationDoseText.shown(stored).startsWith("$beside\u00A0"))
                assertEquals(tag, 2.5, MedicationDetailStore.parseHeadlineDose("2,5 mg"))
                assertEquals(tag, 2.5, MedicationDetailStore.parseHeadlineDose("2.5 mg"))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    /**
     * A page keeps what is settled until something it read changes. A dose of tomorrow stands in the ledger alone, and
     * the page went on naming the dose that had just been skipped.
     */
    @Test
    fun `however a dose is written, an open page knows it at once`() = onMain {
        val (tomorrow, later) = listOf(1L, 2L).map { morning.plus(Duration.ofDays(it)) }
        begin(slots = listOf(morning, noon, tomorrow, later))
        val phone = Phone().open()
        val page = derivedStateOf { phone.store.settledDoses() }
        suspend fun writes(what: String, write: suspend () -> Unit) {
            val before = page.value
            write()
            assertEquals(what, phone.store.settledDoses().toSet(), page.value.toSet())
            assertNotEquals(what, before.toSet(), page.value.toSet())
        }
        writes("skipped in the form") { phone.store.logIntakeFree("med-1", takenAt = now, skipped = true, scheduledFor = tomorrow) }
        writes("a tap") { phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, now) }
        isDown = true
        writes("a tap that waits") { phone.store.markIntakeQuick(phone.row(noon).id, IntakeStatus.skipped, now) }
        writes("the form, and it waits") { phone.store.logIntakeFree("med-1", takenAt = now, skipped = true, scheduledFor = later) }
    }

    @Test
    fun `the notes are made again from what waits, and end with it`() = onMain {
        val phone = Phone().open()
        isDown = true
        phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.taken, now)
        phone.store.logIntakeFree("med-1", takenAt = now, skipped = true, scheduledFor = noon)
        isDown = false

        // Another process, which ended before it could write its note.
        val ledger = ResolvedDoseLedger(folder.root.resolve("next.json"))
        val repo = phone.repository(ledger)
        repo.reconcileOwnDoseNotes(owner = "hermetic-user")
        val store = phone.pages(repo, ledger)
        store.load(force = true)
        assertEquals(listOf(IntakeStatus.taken, IntakeStatus.skipped), listOf(morning, noon).map { slot -> store.todayIntakes.first { it.scheduledAt == slot }.status })

        // One that ended after the row was gone: the note must not outlive the next answer.
        phone.world.outbox.clearAll()
        repo.reconcileOwnDoseNotes(owner = "hermetic-user")
        now = now.plusSeconds(60)
        store.load(force = true)
        assertEquals("the server says open", IntakeStatus.pending, store.todayIntakes.first { it.scheduledAt == morning }.status)
    }

    // MARK: - Later

    @Test
    fun `later touches no dose, and one that is over is not sent`() = onMain {
        val phone = Phone().open()
        fun recorded() = doses.live.map { listOf(it.id, it.takenAt, it.skipped, it.key) }
        val before = recorded()
        assertEquals(WriteOutcome.Success, phone.store.markIntakeQuick(phone.row(morning).id, IntakeStatus.snoozed, now))
        assertEquals(before, recorded())
        isDown = true
        phone.store.markIntakeQuick(phone.row(noon).id, IntakeStatus.snoozed, now)
        isDown = false
        now = now.plusSeconds(3600)
        phone.sendWhatWaits()
        assertEquals("half an hour later is past", 1, doses.snoozes.size)
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
    }

    // MARK: - The nights the clocks change

    /** In October the night has an hour more, and in March the day has no 02:30 at all. */
    @Test
    fun `in the nights the clocks change every dose is the one that was tapped`() = onMain {
        val autumn = listOf("2026-10-24T22:30:00Z", "2026-10-25T00:30:00Z", "2026-10-25T02:30:00Z", "2026-10-25T22:30:00Z")
        val spring = listOf("2027-03-27T23:30:00Z", "2027-03-28T00:30:00Z", "2027-03-28T01:00:00Z", "2027-03-28T21:30:00Z")
        for (night in listOf(autumn, spring).map { day -> day.map(Instant::parse) }) for (waits in listOf(false, true)) {
            begin(slots = night)
            now = night.first().plusSeconds(60)
            val phone = Phone().open()
            assertEquals("the whole day, 25 hours or 23", night, phone.store.derivedTodayIntakes.map { it.scheduledAt })
            for ((index, slot) in night.withIndex()) {
                now = slot.plusSeconds(300)
                isDown = waits
                val status = if (index % 2 == 0) IntakeStatus.taken else IntakeStatus.skipped
                phone.store.markIntakeQuick(phone.row(slot).id, status, now)
                isDown = false
                phone.sendWhatWaits()
                val row = checkNotNull(doses.at(slot))
                assertEquals("$slot, waited $waits", status == IntakeStatus.taken, row.holdsTake)
                assertEquals("$slot, waited $waits", status == IntakeStatus.skipped, row.skipped)
                assertEquals("those to come are open", emptyList<Instant>(), night.drop(index + 1).filter { doses.at(it)?.holdsAnswer == true })
            }
            assertEquals("no dose beside the plan", night.size, doses.live.size)
            assertEquals(emptyList<String>(), byRow())
        }
    }

    /**
     * A server before 1.51 has the dose of 02:30 on the second of the two, and this phone rings at the first. Taken or
     * skipped from there, on time, late or the evening before, it is the one dose of that night on both sides.
     */
    @Test
    fun `a server that means the second of two times has the same one dose`() = onMain {
        val (first, second) = listOf("2027-10-31T00:30:00Z", "2027-10-31T01:30:00Z").map(Instant::parse)
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) for (at in listOf(first.minusSeconds(4 * 3600), first.minusSeconds(59 * 60), first.minusSeconds(30 * 60), first.minusSeconds(60), first, second.plusSeconds(300), first.plusSeconds(7 * 3600))) {
            begin(slots = listOf(second))
            instead = { if (it.url.encodedPath == "/api/medications") Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"nextDueAt":"$second","schedules":[{"windowStart":"02:30","timesOfDay":["02:30"]}]}]""") else null }
            now = maxOf(first.minusSeconds(3600), at)
            val phone = Phone().open()
            KnownServerVersion.record(ServerVersionInfo("1.50.2"), phone.defaults)
            MedicationCapabilities.record(MedicationCapabilities.flags(doses.features.toList()), phone.defaults)
            phone.store.derivedIntakeSynthesisEnabledProvider = { true }
            val what = "$status at $at"
            assertEquals("$what: one row, on the first", listOf(first), phone.store.derivedTodayIntakes.map { it.scheduledAt })
            assertEquals(what, first, phone.store.medications.single().nextDueAt)
            // From the notification: by the time this phone rings at.
            phone.repo.recordFromReminder("med-1", scheduledFor = first, status = status, takenAt = at)
            val row = checkNotNull(doses.at(second))
            assertEquals(what, status == IntakeStatus.taken, row.holdsTake)
            assertEquals(what, status == IntakeStatus.skipped, row.skipped)
            assertEquals("$what: no second dose", 1, doses.live.size)
            phone.store.load(force = true)
            assertEquals(what, listOf(first to status), phone.store.derivedTodayIntakes.map { it.scheduledAt to it.status })
            val settled = MedicationReminderCompletion.resolvedSlots(phone.store.todayIntakes)
            val rings = DoseAlarmPlan.plan(phone.store.medications, first.minusSeconds(60), deviceTimeZone = berlin, accountTimeZone = berlin, resolved = settled)
            assertEquals("$what: nothing rings for it, at neither of the two", emptyList<Instant>(), rings.map { it.ringsAt }.filter { it <= second })
        }
    }

    /** The hour before the first is more than one before the second, and then the name alone files an extra dose. */
    @Test
    fun `the form names the dose of the second time as well, at once and from the queue`() = onMain {
        val (first, second) = listOf("2027-10-31T00:30:00Z", "2027-10-31T01:30:00Z").map(Instant::parse)
        for (waits in listOf(false, true)) for (minutes in listOf(1L, 30L, 59L, 60L)) {
            begin(slots = listOf(second))
            val at = first.minusSeconds(minutes * 60)
            now = at
            val phone = Phone().open()
            KnownServerVersion.record(ServerVersionInfo("1.50.2"), phone.defaults)
            isDown = waits
            try {
                phone.repo.logIntakeReturningSlot("med-1", scheduledFor = first, takenAt = at, skipped = false)
            } catch (error: HLError) {
                assertTrue("$error", waits && error.shouldPersistToOutbox)
            }
            isDown = false
            phone.sendWhatWaits()
            assertEquals("$minutes minutes before, waited $waits", listOf(second to at), doses.live.map { it.scheduledFor to it.takenAt })
        }
    }

    /** Updated between the two, a server may list both. */
    @Test
    fun `both times in one list are one dose`() = onMain {
        val (first, second) = listOf("2027-10-31T00:30:00Z", "2027-10-31T01:30:00Z").map(Instant::parse)
        for (answered in listOf(first, second)) {
            begin(slots = listOf(first, second))
            now = second.plusSeconds(600)
            doses.takenElsewhere(answered, at = answered)
            assertEquals("$answered", listOf(first to IntakeStatus.taken), Phone().open().store.derivedTodayIntakes.map { it.scheduledAt to it.status })
        }
    }

    /** What the start page, the card and the alarms make of one night. The ask names the dose by [asked], whichever 02:30 the server means. */
    private suspend fun night(asked: Instant, plan: List<Instant>, server: String = "1.51.0", happened: () -> Unit): Night {
        begin(slots = plan)
        times = plan.map { it.atZone(berlin).toLocalTime().toString() }
        now = plan.max().plusSeconds(1800)
        happened()
        val phone = Phone()
        KnownServerVersion.record(ServerVersionInfo(server), phone.defaults)
        phone.store.derivedIntakeSynthesisEnabledProvider = { true }
        phone.open()
        val hint = DailyPriorityItem(
            kind = "dose_window", itemKey = "dose_window:med-1:$asked", title = "Overdue", body = null, status = "warning",
            actions = listOf(DailyPriorityItem.Action(labelKey = "daily.action.logDose", intent = "dose.log", href = "/medications?highlight=med-1")),
            moduleKey = "medications",
        )
        val settled = MedicationReminderCompletion.resolvedSlots(phone.store.todayIntakes)
        val evening = plan.min().minusSeconds(3600)
        return Night(
            asks = MedicationDigestFilter.visible(listOf(hint), phone.store.todayState).isNotEmpty(),
            open = phone.store.derivedTodayIntakes.filter { it.status == IntakeStatus.pending }.map { it.scheduledAt },
            rings = DoseAlarmPlan.plan(phone.store.medications, evening, deviceTimeZone = berlin, accountTimeZone = berlin, resolved = settled)
                .map { it.ringsAt }.filter { it <= plan.max().plusSeconds(3600) },
        )
    }

    private data class Night(val asks: Boolean, val open: List<Instant>, val rings: List<Instant>)

    private val twice = listOf("2027-10-31T00:30:00Z", "2027-10-31T01:30:00Z").map(Instant::parse)

    @Test
    fun `an answered dose is not asked for by its other time`() = onMain {
        for (stands in twice) for (asked in twice) for (skips in listOf(false, true)) {
            val version = if (stands == twice.first()) "1.51.0" else "1.50.2"
            val night = night(asked, plan = listOf(stands), version) { if (skips) doses.skippedElsewhere(stands) else doses.takenElsewhere(stands, at = stands.plusSeconds(300)) }
            assertEquals("stands on $stands, asked for $asked, skipped $skips", Night(asks = false, open = emptyList(), rings = emptyList()), night)
        }
    }

    /** An extra dose counts on its own minute alone, and that one is no dose of the plan. */
    @Test
    fun `an extra dose at the second of two times leaves the planned one open`() = onMain {
        val (first, second) = twice
        for (asked in twice) {
            assertEquals("asked for $asked", Night(asks = true, open = listOf(first), rings = listOf(first)), night(asked, plan = listOf(first)) { doses.takenBeside(second) })
            val old = night(asked, plan = listOf(second), server = "1.50.2") { doses.takenBeside(first) }
            assertEquals("the other way round, asked for $asked", true to listOf(first), old.asks to old.open)
        }
    }

    @Test
    fun `an extra dose recorded here at the second of two times leaves the planned one open, also after a restart`() = onMain {
        val (first, second) = twice
        for (waits in listOf(false, true)) {
            begin(slots = listOf(first))
            now = second
            val phone = Phone().open()
            isDown = waits
            phone.store.logIntakeFree("med-1", takenAt = second, skipped = false, extraDose = true)
            fun open() = phone.store.derivedTodayIntakes.filter { it.status == IntakeStatus.pending }.map { it.scheduledAt }
            assertEquals("waits $waits, at once", listOf(first), open())
            isDown = false
            phone.sendWhatWaits()
            phone.store.load(force = true)
            assertEquals("waits $waits, read again", listOf(first), open())
            val kept = hlJson.encodeToString(phone.store.todayIntakes)
            assertEquals("waits $waits, from the disk", phone.store.todayIntakes, hlJson.decodeFromString<List<MedicationIntake>>(kept))
        }
    }

    /** So does 1.50 list a skip of the planned dose: on the second time and on no slot. */
    @Test
    fun `a skip listed on no slot at the second of two times is the planned one`() {
        val row = """{"id":"a","medicationId":"med-1","scheduledAt":"${twice.last()}","takenAt":null,"status":"skipped","state":null,"slotInstant":null}"""
        assertEquals(twice.first(), hlJson.decodeFromString<MedicationIntake>(row).scheduledAt)
    }

    @Test
    fun `the doses an hour before and after the repeated one answer nothing for it`() = onMain {
        val (first, second) = twice
        for (other in listOf("2027-10-30T23:30:00Z", "2027-10-31T02:30:00Z").map(Instant::parse)) for (asked in twice) {
            val night = night(asked, plan = listOf(first, other).sorted()) { doses.takenElsewhere(other, at = other) }
            assertEquals("$other taken, asked for $asked", Night(asks = true, open = listOf(first), rings = listOf(first)), night)
            val extra = night(asked, plan = listOf(first, other).sorted()) { doses.takenElsewhere(first, at = first); doses.takenBeside(second) }
            assertEquals("$other open", Night(asks = true, open = listOf(other), rings = listOf(other)), extra)
        }
    }

    /** In March 02:30 is 03:30, and half past one is another dose. */
    @Test
    fun `the time that never comes is the dose an hour later and no other`() = onMain {
        val (before, moved) = listOf("2027-03-28T00:30:00Z", "2027-03-28T01:30:00Z").map(Instant::parse)
        fun plan(vararg at: Instant) = at.toList()
        assertEquals(Night(asks = false, open = emptyList(), rings = emptyList()), night(moved, plan(moved)) { doses.takenElsewhere(moved, at = moved) })
        assertEquals(Night(asks = true, open = listOf(moved), rings = listOf(moved)), night(moved, plan(before, moved)) { doses.takenElsewhere(before, at = before) })
        assertEquals(Night(asks = true, open = listOf(before), rings = listOf(before)), night(before, plan(before, moved)) { doses.takenElsewhere(moved, at = moved) })
        assertEquals("an extra one there", Night(asks = true, open = listOf(moved), rings = listOf(moved)), night(moved, plan(moved)) { doses.takenBeside(before) })
    }

    // MARK: - The way by the row is closed

    @Test
    fun `the repository sends neither taken nor skipped by a row, and the queue neither`() = onMain {
        val phone = Phone().open()
        for (status in listOf(IntakeStatus.taken, IntakeStatus.skipped)) {
            val refused = runCatching { phone.repo.record(phone.row(morning).id, status, now) }.exceptionOrNull()
            assertEquals(IntakeWriteRefusal.byRowID, refused)
            // As a build of another day may have left it.
            phone.world.outbox.enqueue(
                OutboxQueue.Operation(
                    kind = OutboxKind.takeMedication,
                    payload = OutboxQueue.Payloads.encode(MedicationsRepository.IntakeUpdate(phone.row(morning).id, status.rawValue, now)),
                ),
            )
        }
        for (patch in listOf(MedicationsRepository.IntakePatch(skipped = true), MedicationsRepository.IntakePatch(takenAt = now, skipped = false))) {
            val payload = OutboxQueue.Payloads.UpdateIntake("med-1", phone.row(morning).id, patch)
            phone.world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.updateIntake, payload = OutboxQueue.Payloads.encode(payload)))
        }
        val delete = OutboxQueue.Payloads.DeleteIntake("med-1", phone.row(morning).id)
        phone.world.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.deleteIntake, payload = OutboxQueue.Payloads.encode(delete)))
        phone.sendWhatWaits()
        assertEquals("nothing went out", emptyList<String>(), server.asked.filter { !it.startsWith("GET") })
        assertFalse(checkNotNull(doses.at(morning)).holdsAnswer)
        assertEquals("told, five times", 5, phone.givenUp.size)
        assertEquals(emptyList<OutboxKind>(), phone.waiting())
    }

    // MARK: - Over midnight

    /** Entered at 00:10: the form and a tap without a row offer last evening's dose, and it is the one that is written. */
    @Test
    fun `a dose of last evening entered after midnight closes its slot`() = onMain {
        val late = Instant.parse("2026-12-23T22:30:00Z")
        val next = Instant.parse("2026-12-24T07:00:00Z")
        begin(slots = listOf(late, next))
        times = listOf("08:00", "23:30")
        now = Instant.parse("2026-12-23T23:10:00Z")
        val phone = Phone().open()
        val medication = phone.store.medications.single()
        fun meantByATap() = phone.store.tapDose(medication, now).named?.scheduledAt
        assertEquals(late, meantByATap())

        val known = phone.store.formDaySlots(medication, day = now) as IntakeSlotAttribution.DaySlots.Known
        assertEquals(listOf(late, next), known.slots.map { it.instant })
        val reach = IntakeSlotAttribution.inReach(known.slots, now, Calendar(berlin))
        val attribution = IntakeSlotAttribution.resolve(now, IntakeSlotAttribution.DaySlots.Known(reach), skipped = false, countNear = true)
        val write = IntakeFormWrite(attribution, now, skipped = false, dose = "", configuredDose = "")
        val outcome = phone.store.logIntakeFree(
            "med-1", write.takenAt, write.skipped, scheduledFor = write.scheduledFor, forceSlotInstant = write.forceSlotInstant, extraDose = write.extraDose,
        )
        assertEquals(WriteOutcome.Success, outcome)
        assertEquals(now, doses.at(late)?.takenAt)
        assertNull(doses.at(next)?.takenAt)
        assertEquals("no row beside the plan", 2, doses.live.size)
        assertEquals("taken, it is not meant again", next, meantByATap())
    }

    /** The rules hold for whoever goes through the repository. A page, a receiver or a widget that writes by itself is found here. */
    @Test
    fun `nobody writes a dose past the repository`() {
        val write = Regex(
            "\"/api/medications/[^\"]*intake|OutboxKind\\.(takeMedication|logMedicationIntake|updateIntake|deleteIntake)" +
                "|Payloads\\.(ReminderIntake|LogMedicationIntake|UpdateIntake|DeleteIntake)",
        )
        val may = mapOf(
            "BulkUploadGate.kt" to "names the paths that take turns",
            "AppContainer.kt" to "names the kinds after which the doses are read again",
        )
        val sources = File("..").walk().onEnter { it.name !in setOf("build", ".git", ".gradle", ".ios") }
            .filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath && "/testing/" !in it.invariantSeparatorsPath }.toList()
        assertTrue("every module is read: ${sources.size}", sources.size > 400)
        val found = sources.filter { write.containsMatchIn(it.readText()) }
        assertTrue("the pattern finds the repository", found.any { it.name == "MedicationsRepository+ReminderIntake.kt" })
        assertEquals(
            emptyList<String>(),
            found.filter { it.name !in may && "/data/src/main/kotlin/dev/healthlog/android/repositories/" !in it.invariantSeparatorsPath }.map { it.name },
        )
    }
}
