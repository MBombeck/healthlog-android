package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.OwnDoseWrite
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.ResolvedSlotsRoute
import dev.healthlog.android.repositories.noteOwnWrite
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.iso8601
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What reaches the alarms from the stores, and that nothing of an account is left with them. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalRemindersTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val folder = TemporaryFolder()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val defaults = InMemoryUserDefaults()
    private val phone = Phone()

    @Volatile
    private var status = "pending"

    init {
        // At midday, whenever the tests run: before six in the morning the dose of eight is far too early to count.
        HLClock.hold(Instant.parse("2026-12-23T12:00:00Z"), ZoneId.of("UTC"))
    }

    private val eight: Instant = HLClock.now().atZone(ZoneId.of("UTC")).toLocalDate().atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)

    private val lastNight: Instant = eight.minusSeconds(10 * 60 * 60)

    @Volatile
    private var settledLastNight = true

    @Volatile
    private var asks: Boolean? = true

    @Volatile
    private var hour = 20

    /** The rule of the medication. "Every third day" is one the app cannot read. */
    @Volatile
    private var rule = "FREQ=DAILY"

    /** A second plan beside it, with a comma in front. */
    private var beside = ""

    /** The rows of its history. */
    private var planned = ""

    /** Holds the answers about other days. */
    @Volatile
    private var windowGate: CountDownLatch? = null

    private class Phone : LocalReminders {
        /** In the order it was told. */
        val told = CopyOnWriteArrayList<String>()

        @Volatile
        var last: ReminderSnapshot? = null

        override suspend fun update(snapshot: ReminderSnapshot) {
            told += "update"
            last = snapshot
        }

        /** Holds the next [replan] until it is completed. */
        @Volatile
        var gate: CompletableDeferred<Unit>? = null

        @Volatile
        var open = emptyList<DoseAlarm>()

        /** By account; null is "none wanted". */
        val moods = CopyOnWriteArrayList<Pair<String, MoodReminder?>>()

        override suspend fun updateMood(ownerID: String, reminder: MoodReminder?) {
            moods += ownerID to reminder
        }

        override suspend fun replan() {
            told += "replan"
            gate?.await()
        }

        override suspend fun openDoses() = open
        override suspend fun wordingChanged() = Unit

        override suspend fun clear() {
            told += "clear"
            last = null
        }

        override suspend fun sayThatTheSessionEnded() {
            told += "ended"
        }

        var showsNotices = true
        override fun sayAlreadyTaken(already: MedicationAlreadyTaken): Boolean {
            told += "already"
            return showsNotices
        }

        override suspend fun appOpened() = Unit
        override fun access() = ReminderAccess(showsNotifications = true, showsDoses = true, ringsOnTime = true, isBatteryRestricted = false)
        override val asksForNotifications = false
        override fun fix(obstacle: ReminderAccess.Obstacle) = Intent()
        override fun notificationSettings() = Intent()
        override suspend fun accessChanged() = Unit
        override suspend fun next(): Instant? = null
        override suspend fun logEntries() = emptyList<ReminderLog.Entry>()
        override suspend fun logText() = ""
        override fun showTest() = Unit
    }

    @Before
    fun start() {
        Dispatchers.setMain(main)
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults(mapOf("hl.profile.timeZoneIdentifier" to "UTC")))
        server.answer = ::answer
    }

    @After
    fun stop() {
        // They outlive the container, and wait for a main thread that is gone: a dose of the next test would never return.
        OwnDoseWrite.onRecorded = null
        OwnDoseWrite.onGivenUp = null
        OwnDoseWrite.onEdited = null
        HLClock.release()
        letGoOfMain()
        main.close()
    }

    @Volatile
    private var listIsDown = false

    /** Taking a dose by hand does not reach the server. */
    @Volatile
    private var isDown = false

    private fun answer(request: RecordedRequest): Answer = when (request.url.encodedPath) {
        "/api/medications/med-1/intake" -> if (isDown) Answer(503) else Answer.data("""{"events":[],"meta":{"total":0,"limit":25,"offset":0}}""")
        "/api/medications" -> if (request.method == "POST") {
            Answer.data("""{"id":"med-2","name":"Magnesium","dose":"300 mg","active":true,"schedules":[]}""")
        } else if (listIsDown || listRefusal != Answer(503)) {
            listRefusal
        } else {
            listGate?.await(5, TimeUnit.SECONDS)
            Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[{"windowStart":"08:00","windowEnd":"09:00","timesOfDay":["08:00"],"rrule":"$rule"}$beside]}]""")
        }
        "/api/medications/intake" -> if (request.method == "POST") {
            Answer.data("""{"id":"intake-1","medicationId":"med-1","scheduledFor":"${iso8601(eight)}","takenAt":"${iso8601(eight)}","status":"taken"}""")
        } else {
            Answer.data("""[{"id":"intake-1","medicationId":"med-1","scheduledAt":"${iso8601(eight)}","status":"$status"}]""")
        }
        "/api/medications/med-1/dose-history" -> Answer.data("""{"from":"${iso8601(eight)}","to":"${iso8601(eight)}","rows":[$planned]}""")
        "/api/medications/resolved-slots" -> {
            // What the server knew when it was asked.
            val slots = if (settledLastNight) """{"slotInstant":"${iso8601(lastNight)}","state":"taken"}""" else ""
            windowGate?.await(5, TimeUnit.SECONDS)
            Answer.data("""{"medications":[{"medicationId":"med-1","slots":[$slots]}]}""")
        }
        "/api/user/profile", "/api/auth/me" -> Answer.data("""{"id":"user-a","username":"anna","email":"anna@example.com","moodReminderEnabled":$asks}""")
        "/api/mood-entries" -> Answer.data("""{"entries":[{"id":"mood-1","mood":"GUT","tags":[],"moodLoggedAt":"${iso8601(eight)}"}],"meta":{"total":1,"limit":500,"offset":0}}""")
        "/api/auth/me/notification-prefs" -> Answer.data("""{"mood":{"reminderHour":$hour}}""")
        "/api/medications/intake/bulk" -> Answer.data("""{"entries":[{"index":0,"status":"inserted","id":"row-1"}]}""")
        else -> Answer.data("{}")
    }

    /** [files]: where a container keeps what this phone noted. */
    private fun container(files: File? = null, shelf: SWRCache = SWRCache.makeInMemory(context)) = InMemoryKeychain(
        mapOf(KeychainKey.serverURL to server.baseURL.toString(), KeychainKey.authToken to "bearer-a", KeychainKey.refreshToken to "refresh-a", KeychainKey.userID to "user-a"),
    ).let { keychain ->
        AppContainer(
            environment = environment(server), keychain = keychain, defaults = defaults, networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { shelf }, webAuthenticationDriver = null,
            filesDirectory = files,
        ).also {
            it.connectLocalReminders(phone)
            it.activateStoredSession()
        }
    }

    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }

    @Test
    fun `the plan and what is settled, also when it was recorded elsewhere`() = onMain {
        val container = container()
        container.refreshForReminders()
        assertEquals(listOf("med-1"), phone.last?.medications?.map { it.id })
        assertEquals("user-a", phone.last?.ownerID)
        assertEquals(emptyList<Any>(), phone.last?.resolved)
        // The pill box was faster.
        status = "taken"
        container.refreshForReminders()
        assertEquals(listOf(eight), phone.last?.resolved?.map { it.scheduledAt })
    }

    @Test
    fun `later is handed on with the dose it is about, and only while it lies ahead`() = onMain {
        val container = container()
        val until = HLClock.now().plusSeconds(1800).truncatedTo(ChronoUnit.SECONDS)
        status = "snoozed\",\"snoozedUntil\":\"${iso8601(until)}"
        container.refreshForReminders()
        assertEquals(listOf("med-1" to eight to until), phone.last?.snoozes?.map { it.alarm.medicationId to it.alarm.slot to it.until })
        status = "snoozed\",\"snoozedUntil\":\"${iso8601(HLClock.now().minusSeconds(60))}"
        container.refreshForReminders()
        assertEquals(emptyList<Any>(), phone.last?.snoozes)
    }

    @Test
    fun `a dose marked in the app reaches them at once`() = onMain {
        // Right after midnight eight o'clock is so far ahead that the dose would be an extra one.
        HLClock.hold(eight.plusSeconds(300), ZoneId.of("UTC"))
        val container = container()
        container.refreshForReminders()
        container.medicationsStore.markIntakeQuick(container.medicationsStore.derivedTodayIntakes.single().id, IntakeStatus.taken)
        container.localReminders?.settle()
        assertEquals(1, phone.last?.resolved?.size)
    }

    /** The phone still has the plan of the last answer. An empty list nobody confirmed must not take its alarms. */
    @Test
    fun `a stored list without a medication silences nothing until the server says so`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        shelf.write(CacheKey.MedicationsList, "[]".encodeToByteArray())
        listIsDown = true
        val container = container(shelf = shelf)
        container.medicationsStore.load(force = true)
        container.localReminders?.settle()
        assertEquals(emptyList<String>(), phone.told.toList())
        listIsDown = false
        container.medicationsStore.load(force = true)
        container.localReminders?.settle()
        assertEquals(listOf("med-1"), phone.last?.medications?.map { it.id })
    }

    /** An old empty list, and the server fails while a medication is entered: what stands there now is the person's own. */
    @Test
    fun `a medication entered beside a stored empty list gets its reminder`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        shelf.write(CacheKey.MedicationsList, "[]".encodeToByteArray())
        listIsDown = true
        val container = container(shelf = shelf)
        container.medicationsStore.load(force = true)
        assertEquals(MedicationsStore.WriteOutcome.Success, container.medicationsStore.create(MedicationsRepository.MedicationCreate(name = "Magnesium", dose = "300 mg")))
        container.localReminders?.settle()
        assertEquals(listOf("med-2"), phone.last?.medications?.map { it.id })
        assertEquals("it joins what is planned", false, phone.last?.isWholeList)
        phone.told.clear()
        val restarted = container(shelf = shelf)
        restarted.medicationsStore.load(force = true)
        restarted.localReminders?.settle()
        assertEquals("nor does the next start take it for the whole list", emptyList<String>(), phone.told.filter { it == "update" })
        listIsDown = false
        container.medicationsStore.load(force = true)
        container.localReminders?.settle()
        assertEquals(true, phone.last?.isWholeList)
    }

    /** Holds the answer to the list of medications. */
    @Volatile
    private var listGate: CountDownLatch? = null

    /** What the reminders keep on their own is touched only by a list that was read: every order in which it can be missing. */
    @Test
    fun `as long as no list is read no alarm is touched, whatever else arrives`() = onMain {
        val files = folder.newFolder()
        val shelf = SWRCache.makeInMemory(context)
        val first = container(files, shelf)
        first.refreshForReminders()
        // The dose makes the stored list old, and the row may be gone altogether by the next start.
        first.medicationsStore.markIntakeQuick(first.medicationsStore.derivedTodayIntakes.single().id, IntakeStatus.taken)
        first.localReminders?.settle()
        shelf.remove(listOf(CacheKey.MedicationsList))

        for ((what, gate) in listOf("the list fails" to null, "the list is slow" to CountDownLatch(1))) {
            phone.told.clear()
            listIsDown = gate == null
            listGate = gate
            val restarted = container(files, shelf)
            val load = launch { restarted.refreshForReminders() }
            val store = restarted.medicationsStore
            repeat(500) { if (store.lastFreshTodayIntakesAt == null) delay(5) }
            assertTrue("$what: the doses are there", store.todayIntakes.isNotEmpty())
            if (gate == null) load.join()
            restarted.localReminders?.settle()
            assertEquals(what, emptyList<String>(), phone.told.filter { it == "update" || it == "clear" })
            listGate = null
            gate?.countDown()
            load.join()
            restarted.localReminders?.settle()
            if (gate != null) assertEquals("$what: with the list the plan follows", listOf("med-1"), phone.last?.medications?.map { it.id })
        }
    }

    /** The one refusal that takes the list from the page: the alarms of the phone stand until somebody says what is to be taken. */
    @Test
    fun `a list the server denies takes no alarm`() = onMain {
        val container = container()
        container.refreshForReminders()
        phone.told.clear()
        listRefusal = Answer.refusal(403, "auth.forbidden")
        container.refreshForReminders()
        assertEquals(emptyList<String>(), phone.told.filter { it == "clear" })
        assertTrue("an empty plan reached them", phone.last?.medications?.isNotEmpty() != false)
        // Switched off is such a word, with or without a list.
        container.moduleGate.applyDisabled(wireKey = "medications")
        container.localReminders?.settle()
        assertEquals(emptyList<Any>(), phone.last?.medications)
    }

    /** A proxy answers for a server that starts anew. That is no word about the list, and nobody has "no medications yet". */
    @Test
    fun `a refusal that is not the server's own leaves the list and every alarm`() = onMain {
        val container = container()
        container.refreshForReminders()
        for (answer in listOf(Answer(404, "<html><body>404 page not found</body></html>"), Answer(403, "Forbidden"), Answer(502, "<html>Bad Gateway</html>"))) {
            phone.told.clear()
            listRefusal = answer
            container.refreshForReminders()
            assertEquals("$answer", listOf("med-1"), container.medicationsStore.medications.map { it.id })
            assertTrue("$answer: the page says that it is old", container.medicationsStore.isShowingStaleCache)
            assertEquals("$answer", emptyList<String>(), phone.told.filter { it == "clear" })
            assertEquals("$answer", listOf("med-1"), phone.last?.medications?.map { it.id })
        }
        listRefusal = Answer.refusal(404, "http.not_found")
        container.refreshForReminders()
        assertEquals("the server itself says so", emptyList<Any>(), container.medicationsStore.medications)
    }

    @Volatile
    private var listRefusal = Answer(503)

    /** The list could not be read, a new medication was entered, and the next start has no connection. */
    @Test
    fun `a medication entered beside a list nobody read does not pass for the whole list`() = onMain {
        val shelf = SWRCache.makeInMemory(context)
        listIsDown = true
        val first = container(shelf = shelf)
        first.medicationsStore.load(force = true)
        assertEquals(MedicationsStore.WriteOutcome.Success, first.medicationsStore.create(MedicationsRepository.MedicationCreate(name = "Magnesium", dose = "300 mg")))
        val restarted = container(shelf = shelf)
        restarted.medicationsStore.load(force = true)
        restarted.localReminders?.settle()
        assertEquals(emptyList<String>(), phone.told.toList())
    }

    /** The server files it as an extra dose, so the planned one is still to come and rings. Named by the app it is that dose. */
    @Test
    fun `a dose without a slot that waits for a connection leaves the reminder four hours later`() = onMain {
        for (named in listOf(null, eight)) {
            val container = container(folder.newFolder())
            container.refreshForReminders()
            isDown = true
            val store = container.medicationsStore
            val outcome = store.logIntakeFree("med-1", takenAt = eight.minusSeconds(4 * 60 * 60), skipped = false, forceSlotInstant = named)
            assertEquals(MedicationsStore.WriteOutcome.Queued, outcome)
            container.refreshForReminders()
            container.localReminders?.settle()
            assertEquals("named $named", listOfNotNull(named), phone.last?.resolved?.map { it.scheduledAt })
            assertEquals("named $named", if (named == null) IntakeStatus.pending else IntakeStatus.taken, store.todayIntakes.single().status)
        }
    }

    /** The server would count it for the dose that rings, or ask whether it was that one. Until then the phone is quiet. */
    @Test
    fun `a dose without a slot that waits silences the one it is most likely for`() = onMain {
        for (minutes in listOf(-60L, 20L, 240L)) {
            val container = container(folder.newFolder())
            container.refreshForReminders()
            isDown = true
            val outcome = container.medicationsStore.logIntakeFree("med-1", takenAt = eight.plusSeconds(minutes * 60), skipped = false)
            assertEquals(MedicationsStore.WriteOutcome.Queued, outcome)
            container.refreshForReminders()
            container.localReminders?.settle()
            assertEquals("$minutes", listOf(eight), phone.last?.resolved?.map { it.scheduledAt })
        }
    }

    @Test
    fun `a dose answered below an open page shows there at once, without the server`() = onMain {
        val container = container(folder.root)
        container.refreshForReminders()
        container.medicationsRepo.noteOwnWrite("med-1", eight, takenAt = eight, skipped = false, writeKey = "answer-1", awaitsUpload = true)
        assertEquals(IntakeStatus.pending, container.medicationsStore.todayIntakes.single().status)
        container.showOwnDoses().join()
        assertEquals("noted ${container.resolvedDoseLedger.read()}, list ${container.medicationsStore.todayIntakes}", IntakeStatus.taken, container.medicationsStore.todayIntakes.single().status)
    }

    @Test
    fun `a waiting dose somebody else had recorded is said by a notification, or by the shell where there is none`() = onMain {
        val container = container()
        container.start()
        while (container.outboxReplay.alreadyTakenNotifier == null) delay(5)
        val already = MedicationAlreadyTaken(takenAt = eight, source = "WEB")
        container.outboxReplay.alreadyTakenNotifier?.invoke(already)
        assertEquals(1, phone.told.count { it == "already" })
        assertEquals("said once", null, container.alreadyTakenNotice.current)
        phone.showsNotices = false
        container.outboxReplay.alreadyTakenNotifier?.invoke(already)
        assertEquals(already, container.alreadyTakenNotice.current)
    }

    private suspend fun awaitMood(what: (Pair<String, MoodReminder?>) -> Boolean) = withTimeout(5_000) { while (phone.moods.lastOrNull()?.let(what) != true) delay(5) }

    @Test
    fun `the evening question reaches the phone with the profile, its hour, an entry and the end of the account`() = onMain {
        val container = container()
        container.settingsStore.load()
        awaitMood { it == "user-a" to MoodReminder(hour = 22, lastEntryAt = null) }
        // Changed in the browser.
        container.localReminders?.refreshMoodReminderHour()
        awaitMood { it.second?.hour == 20 }
        container.moodStore.load()
        awaitMood { it.second?.lastEntryAt == eight }
        asks = false
        container.settingsStore.updateMoodReminderEnabled(false)
        awaitMood { it == "user-a" to null }
        MoodReminderPrefStore.setHour(20, UserDefaults.standard)
        container.performFullLocalLogout(LogoutReason.userInitiated)
        assertEquals("clear", phone.told.last { it == "clear" || it == "update" })
        assertEquals("the next account begins anew", MoodReminderPrefStore.defaultHour, MoodReminderPrefStore.hour(UserDefaults.standard))
    }

    @Test
    fun `a profile that says nothing about the question changes nothing`() = onMain {
        asks = null
        val container = container()
        container.localReminders?.offerMood()
        container.settingsStore.load()
        container.localReminders?.refreshMoodReminderHour()
        delay(100)
        assertEquals(emptyList<Any>(), phone.moods.toList())
    }

    private val windows: List<RecordedRequest>
        get() = server.requests.filter { it.url.encodedPath == "/api/medications/resolved-slots" }

    private fun rang(at: Instant) = DoseAlarm("med-1", occurrence = at, ringsAt = at, closesAt = at.plusSeconds(3600))

    @Test
    fun `last night's dose is looked for once today's list no longer has it, also with a daily plan`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        val container = container()
        container.refreshForReminders()
        assertEquals("today's list says it all", 0, windows.size)
        phone.open = listOf(rang(lastNight))
        container.refreshForReminders()
        assertEquals(listOf(lastNight), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
        assertEquals(null, windows.last().url.queryParameter("from"))
    }

    private suspend fun AppContainer.takeBack(slot: Instant, landed: Boolean = false) = with(medicationsStore) {
        finishIntakeTakenBack(MedicationsStore.IntakeTakenBack("med-1", slotAt = slot), landed, checkNotNull(captureAuthenticatedSessionLease()))
        localReminders?.settle()
    }

    @Test
    fun `a dose of another day that is taken back is open again at once, and the window is asked anew`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        val container = container()
        phone.open = listOf(rang(lastNight))
        container.refreshForReminders()
        assertEquals(listOf(lastNight), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
        container.takeBack(lastNight)
        assertEquals(emptyList<Instant>(), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
        val asked = windows.size
        container.refreshForReminders()
        assertTrue("not five minutes later", windows.size > asked)
    }

    @Test
    fun `the server's window names the doses of a rule the app cannot read, and a new rule is asked for at once`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        rule = "FREQ=DAILY;INTERVAL=3"
        val container = container()
        container.refreshForReminders()
        val named = checkNotNull(phone.last).named.single()
        assertEquals(listOf(lastNight), named.slots)
        assertEquals(phone.last?.medications?.single()?.schedule, named.schedule)
        val asked = windows.size
        container.refreshForReminders()
        assertEquals("within five minutes not again", asked, windows.size)
        rule = "FREQ=DAILY;INTERVAL=5"
        container.refreshForReminders()
        assertEquals("a new rule", asked + 1, windows.size)
        assertEquals(phone.last?.medications?.single()?.schedule, phone.last?.named?.single()?.schedule)
    }

    /** Which plan the last dose was of only the server knows. */
    @Test
    fun `it names those of a plan counted from the last dose beside another one`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        beside = """,{"windowStart":"20:00","timesOfDay":["20:00"],"rollingIntervalDays":3}"""
        val ahead = eight.plusSeconds(12 * 3600)
        planned = """{"kind":"slot","at":"${iso8601(ahead)}","status":"upcoming"},{"kind":"slot","at":"${iso8601(eight)}","status":"taken_on_time","intake":{"id":"intake-1","scheduledFor":"${iso8601(eight)}","skipped":false}}"""
        container().refreshForReminders()
        assertEquals("the window has what is settled, the history the open one", listOf(lastNight, ahead), checkNotNull(phone.last).named.single().slots)
    }

    @Test
    fun `a history it cannot read names nothing, so what was named before stays`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        beside = """,{"windowStart":"20:00","timesOfDay":["20:00"],"rollingIntervalDays":3}"""
        planned = "{"
        container().refreshForReminders()
        assertEquals(emptyList<Instant>(), checkNotNull(phone.last).named.single().slots)
    }

    @Test
    fun `without the route nobody names them`() = onMain {
        rule = "FREQ=DAILY;INTERVAL=3"
        container().refreshForReminders()
        assertEquals(emptyList<Any>(), phone.last?.named)
        assertEquals(0, windows.size)
    }

    @Test
    fun `a dose taken back is said to be open also by a process that has not asked for the window`() = onMain {
        val container = container()
        container.refreshForReminders()
        container.takeBack(lastNight)
        assertEquals(null, phone.last?.resolvedBeyondToday)
        assertEquals(listOf(lastNight), phone.last?.takenBack?.map { it.scheduledAt })
    }

    @Test
    fun `while the deletion waits the server still counts the dose, and afterwards its word stands again`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        val container = container()
        phone.open = listOf(rang(lastNight))
        container.refreshForReminders()
        container.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.takeMedication, payload = "{}".encodeUtf8(), ownerUserID = "user-a"))
        container.takeBack(lastNight)
        container.localReminders?.refreshBeyondToday()
        container.localReminders?.settle()
        assertEquals("still waiting", emptyList<Instant>(), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
        container.outbox.clearAll()
        container.localReminders?.refreshBeyondToday(HLClock.now().plusSeconds(600))
        container.localReminders?.settle()
        assertEquals("somebody has it recorded", listOf(lastNight), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
        assertEquals(emptyList<Any>(), phone.last?.takenBack)
    }

    @Test
    fun `an answer from before a dose was recorded here does not stand for five minutes`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        settledLastNight = false
        val container = container()
        phone.open = listOf(rang(lastNight))
        container.refreshForReminders()
        val feed = checkNotNull(container.localReminders)
        val asked = windows.size
        val gate = CountDownLatch(1).also { windowGate = it }
        val reading = launch { feed.refreshBeyondToday(HLClock.now().plusSeconds(600)) }
        while (windows.size == asked) delay(5)
        OwnDoseWrite.onRecorded?.invoke(OwnDoseWrite.Dose("med-1", listOf(lastNight), taken = true))
        windowGate = null
        gate.countDown()
        reading.join()
        settledLastNight = true
        feed.refreshBeyondToday(HLClock.now().plusSeconds(601))
        feed.settle()
        assertEquals(listOf(lastNight), phone.last?.resolvedBeyondToday?.map { it.scheduledAt })
    }

    @Test
    fun `one that has stood for days is looked for where it lies`() = onMain {
        ResolvedSlotsRoute.record(listOf(ResolvedSlotsRoute.featureKey), defaults)
        val container = container()
        phone.open = listOf(rang(lastNight.minusSeconds(3 * 24 * 60 * 60)))
        container.refreshForReminders()
        assertTrue(Instant.parse(windows.last().url.queryParameter("from")) < lastNight.minusSeconds(2 * 24 * 60 * 60))
    }

    @Test
    fun `a change that is taken back at once keeps nobody waiting`() = onMain {
        status = "taken"
        val container = container()
        container.refreshForReminders()
        val store = container.medicationsStore
        val taken = store.todayIntakes
        val hold = CompletableDeferred<Unit>()
        phone.gate = hold
        val replan = launch { OwnDoseWrite.onRecorded?.invoke(OwnDoseWrite.Dose("med-1", listOf(eight), taken = true)) }
        while ("replan" !in phone.told) delay(5)
        store.todayIntakes = emptyList()
        store.onIntakesDidChange?.invoke()
        store.todayIntakes = taken
        store.onIntakesDidChange?.invoke()
        hold.complete(Unit)
        replan.join()
        withTimeout(5_000) { container.localReminders?.settle() }
        assertEquals(listOf(eight), phone.last?.resolved?.map { it.scheduledAt })
    }

    @Test
    fun `only what this account can send is waited for`() = onMain {
        val container = container()
        fun row(owner: String?, error: String? = null) =
            OutboxQueue.Operation(kind = OutboxKind.takeMedication, payload = "{}".encodeUtf8(), ownerUserID = owner, lastError = error)
        container.outbox.enqueue(row("somebody-else"))
        container.outbox.enqueue(row("user-a", error = "parked:not_stored status=422"))
        assertTrue(container.refreshForReminders())
    }

    @Test
    fun `an area that is switched off reminds of nothing`() = onMain {
        val container = container()
        container.refreshForReminders()
        container.moduleGate.applyDisabled(wireKey = "medications")
        container.localReminders?.settle()
        assertEquals(emptyList<Any>(), phone.last?.medications)
    }

    /** What answers a 401 for every route, and what answers the refresh. */
    private suspend fun afterA401(route: Answer, refresh: Answer, check: suspend (AppContainer) -> Unit) {
        phone.told.clear()
        val container = container()
        container.refreshForReminders()
        container.outbox.enqueue(OutboxQueue.Operation(kind = OutboxKind.takeMedication, payload = "{}".encodeUtf8(), ownerUserID = "user-a"))
        val key = container.outbox.snapshot().single().idempotencyKey
        server.answer = { if (it.url.encodedPath == "/api/auth/refresh") refresh else route }
        container.medicationsStore.load(force = true)
        check(container)
        assertEquals("the entry waits under its own key", listOf(key), container.outbox.snapshot().map { it.idempotencyKey })
        server.answer = ::answer
    }

    private val expired = Answer.refusal(401, "auth.token.expired")
    private val proxy = Answer(401, "<html>sign in to the proxy</html>")

    @Test
    fun `a 401 that is no verdict on the session takes no reminder and nothing that waits`() = onMain {
        val renewed = Answer.data(listOf("token" to "bearer-b", "refreshToken" to "refresh-b").joinToString(",", "{", "}") { (key, value) -> "\"$key\":\"$value\"" })
        for ((route, refresh) in listOf(proxy to proxy, expired to proxy, expired to renewed, expired to Answer.refusal(401, "http.unauthenticated"))) {
            afterA401(route, refresh) { container ->
                delay(300)
                assertTrue("$route $refresh", container.authStore.phase is AuthStore.Phase.Authenticated)
                assertEquals("$route $refresh", emptyList<String>(), phone.told.filter { it == "clear" || it == "ended" })
                assertEquals(listOf("med-1"), phone.last?.medications?.map { it.id })
            }
        }
    }

    /** Whether the reminders go is decided in [LogoutReason.clearsReminders]. */
    @Test
    fun `a session the server ended says so and keeps what waits`() = onMain {
        afterA401(expired, Answer.refusal(401, "auth.refresh.revoked")) { container ->
            withTimeout(5_000) { while (container.authStore.phase !is AuthStore.Phase.Unauthenticated) delay(10) }
            assertEquals(listOf("clear", "ended"), phone.told.takeLast(2))
        }
    }

    @Test
    fun `a sign-out takes them all, and only an ended session says so`() = onMain {
        val container = container()
        container.refreshForReminders()
        container.performFullLocalLogout(LogoutReason.userInitiated)
        assertEquals("clear", phone.told.last())
        assertTrue(phone.last == null)
        container.performFullLocalLogout(LogoutReason.tokenExpired)
        assertEquals(listOf("clear", "ended"), phone.told.takeLast(2))
    }
}
