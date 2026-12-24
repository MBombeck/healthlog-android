package dev.healthlog.android.stores

import android.content.Intent
import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.iso8601
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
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

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val defaults = InMemoryUserDefaults()
    private val phone = Phone()

    @Volatile
    private var status = "pending"
    private val eight: Instant = HLClock.now().atZone(ZoneId.of("UTC")).toLocalDate().atTime(8, 0).toInstant(java.time.ZoneOffset.UTC)

    private class Phone : LocalReminders {
        /** In the order it was told. */
        val told = CopyOnWriteArrayList<String>()

        @Volatile
        var last: ReminderSnapshot? = null

        override suspend fun update(snapshot: ReminderSnapshot) {
            told += "update"
            last = snapshot
        }

        override suspend fun replan() {
            told += "replan"
        }

        override suspend fun clear() {
            told += "clear"
            last = null
        }

        override suspend fun sayThatTheSessionEnded() {
            told += "ended"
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
        Dispatchers.resetMain()
        main.close()
    }

    private fun answer(request: RecordedRequest): Answer = when (request.url.encodedPath) {
        "/api/medications" -> Answer.data("""[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"schedules":[{"windowStart":"08:00","windowEnd":"09:00","timesOfDay":["08:00"],"rrule":"FREQ=DAILY"}]}]""")
        "/api/medications/intake" -> if (request.method == "POST") {
            Answer.data("""{"id":"intake-1","medicationId":"med-1","scheduledFor":"${iso8601(eight)}","takenAt":"${iso8601(eight)}","status":"taken"}""")
        } else {
            Answer.data("""[{"id":"intake-1","medicationId":"med-1","scheduledAt":"${iso8601(eight)}","status":"$status"}]""")
        }
        "/api/medications/intake/bulk" -> Answer.data("""{"entries":[{"index":0,"status":"inserted","id":"row-1"}]}""")
        else -> Answer.data("{}")
    }

    private fun container() = InMemoryKeychain(
        mapOf(KeychainKey.serverURL to server.baseURL.toString(), KeychainKey.authToken to "bearer-a", KeychainKey.refreshToken to "refresh-a", KeychainKey.userID to "user-a"),
    ).let { keychain ->
        AppContainer(
            environment = environment(server), keychain = keychain, defaults = defaults, networkPathMonitor = { it(true) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) }, openCache = { SWRCache.makeInMemory(context) }, webAuthenticationDriver = null,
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
    fun `a dose marked in the app reaches them at once`() = onMain {
        val container = container()
        container.refreshForReminders()
        container.medicationsStore.markIntakeQuick(container.medicationsStore.derivedTodayIntakes.single().id, IntakeStatus.taken)
        container.localReminders?.settle()
        assertEquals(1, phone.last?.resolved?.size)
    }

    @Test
    fun `an area that is switched off reminds of nothing`() = onMain {
        val container = container()
        container.refreshForReminders()
        container.moduleGate.applyDisabled(wireKey = "medications")
        container.localReminders?.settle()
        assertEquals(emptyList<Any>(), phone.last?.medications)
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
