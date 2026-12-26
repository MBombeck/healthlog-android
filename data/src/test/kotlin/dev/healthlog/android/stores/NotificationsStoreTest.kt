package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.NotificationChannelStatus.ChannelState
import dev.healthlog.android.repositories.MedicationSnooze
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.testing.guards.assertClearsEverything
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The switches of the notifications page against a server on this machine: they move at once and go back when it says no. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationsStoreTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val defaults = InMemoryUserDefaults()
    private var refuses = false
    private var conflicts = 0

    @Before
    fun start() {
        Dispatchers.setMain(main)
        MedicationCapabilities.record(MedicationCapabilities.flags(inFeatures = listOf(MedicationCapability.snoozeSetting.rawValue)), defaults = defaults)
        server.answer = ::answer
    }

    @After
    fun stop() {
        letGoOfMain()
        main.close()
    }

    private fun answer(request: RecordedRequest): Answer {
        val path = request.url.encodedPath
        val writes = request.method != "GET"
        return when {
            writes && refuses -> Answer.refusal(422, "notifications.refused")
            writes && path == "/api/auth/me/notification-prefs" && conflicts-- > 0 -> Answer.refusal(409, "notification_prefs_conflict")
            path == "/api/notifications/preferences" -> Answer.data(
                """{"channels":[{"id":"c1","type":"TELEGRAM","label":"Telegram","enabled":true,"globallyEnabled":true}],"preferences":[{"channelId":"c1","eventType":"MOOD_REMINDER","enabled":true}],"eventTypes":["MEDICATION_REMINDER","MOOD_REMINDER"],"eventDefaults":"broken"}""",
            )
            path == "/api/notifications/status" -> Answer.data("""{"channels":[{"id":"c1","type":"TELEGRAM","label":"Telegram","enabled":true,"state":"sleeping","consecutiveFailures":0}]}""")
            path == "/api/auth/me/notification-prefs" -> Answer.data(
                """{"medication":{"lowStockRunwayDays":9,"snoozeMinutes":45,"reorderLeadDays":12,"clientManaged":false},"content":{"detail":"detailed"},"updatedAt":"stamp-${server.requests.size}"}""",
            )
            else -> Answer(404)
        }
    }

    private fun store() = NotificationsStore(NotificationsRepository(World(server).api), swr = null, defaults = defaults, successHold = 1.hours)
    private fun onMain(body: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, body) }
    private fun body(index: Int = server.requests.lastIndex) = server.requests[index].body?.utf8().orEmpty()

    @Test
    fun `what the server says, and one word it says that nobody knows yet`() = onMain {
        val store = store()
        store.load()
        assertEquals(9, store.lowStockRunwayDays)
        assertEquals(12, LowStockRunwayPrefStore.leadDays(defaults))
        assertEquals("every 'later' follows", 45, MedicationSnooze.minutes(defaults))
        assertEquals(true, store.notificationContentDetailed)
        assertEquals(ChannelState.unknown, store.channelStatus("c1")?.state)
        val payload = checkNotNull(store.payload)
        assertTrue("not decided, so the default counts", payload.effectiveEnabled("c1", "MEDICATION_REMINDER"))
        assertTrue(!payload.isEnabled("c1", "MEDICATION_REMINDER"))
    }

    @Test
    fun `a switch goes back when the server refuses`() = onMain {
        val store = store()
        store.load()
        store.toggle("c1", "MEDICATION_REMINDER", to = false)
        assertEquals("""{"channelId":"c1","eventType":"MEDICATION_REMINDER","enabled":false}""", body())
        assertTrue(!checkNotNull(store.payload).effectiveEnabled("c1", "MEDICATION_REMINDER"))
        refuses = true
        store.toggle("c1", "MOOD_REMINDER", to = false)
        assertTrue(checkNotNull(store.payload).effectiveEnabled("c1", "MOOD_REMINDER"))
        assertNotNull(store.error)
        store.setSnoozeMinutes(60)
        assertEquals(45, store.snoozeMinutes)
        assertEquals(45, MedicationSnooze.minutes(defaults))
        store.setNotificationContentDetailed(false)
        assertEquals(true, store.notificationContentDetailed)
    }

    @Test
    fun `off is said as null, and a write names the state it was made from`() = onMain {
        val store = store()
        store.load()
        store.setLowStockRunwayDays(null)
        assertTrue(body(), """"medication":{"lowStockRunwayDays":null}""" in body() && """"baseUpdatedAt":"stamp-""" in body())
        assertNull(LowStockRunwayPrefStore.days(defaults))
        // Somebody else wrote in between: read once more, sent once more, and never with the switch of the iPhone.
        conflicts = 1
        store.setSnoozeMinutes(60)
        assertNull(store.error)
        assertEquals(2, server.requests.count { it.method == "PATCH" && "snoozeMinutes" in it.body?.utf8().orEmpty() })
        assertTrue(server.requests.none { "clientManaged" in it.body?.utf8().orEmpty() })
    }

    @Test
    fun `with the account goes everything`() = assertClearsEverything(
        create = { NotificationsStore(NotificationsRepository(World(server).api), swr = null, defaults = InMemoryUserDefaults()) },
        fill = { store ->
            onMain {
                MedicationCapabilities.record(MedicationCapabilities.flags(inFeatures = listOf(MedicationCapability.snoozeSetting.rawValue)), defaults = defaults)
                store.load()
                store.onMoodReminderHourChanged = {}
                store.setMoodReminderHour(20)
                store.setSnoozeMinutes(60)
                store.retry("c1")
                refuses = true
                store.toggle("c1", "MOOD_REMINDER", to = false)
                refuses = false
            }
        },
        clear = { store -> onMain { store.clearOnLogout() } },
        kept = mapOf(
            "onMoodReminderHourChanged" to "wired once, for every account",
            "isLoading" to "true only while a request runs", "retryingChannelIds" to "the same", "isShowingStaleCache" to "true only between a stored and a fresh answer",
        ),
    )
}
