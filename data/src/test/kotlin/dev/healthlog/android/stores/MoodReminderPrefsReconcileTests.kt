package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.AuthNotificationPrefsPayload
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The hour of the evening question, between the page, the server and the phone. The switch: `LocalRemindersTest`. */
class MoodReminderPrefsReconcileTests : StoreTest() {
    private val defaults = InMemoryUserDefaults()

    private fun store() = NotificationsStore(NotificationsRepository(world.api), swr = null, defaults = defaults)

    @Test
    fun `a new hour is told at once and goes to the server alone`() = onMain {
        server.answer = { Answer.data("""{"mood":{"reminderHour":20},"updatedAt":"stamp"}""") }
        val store = store()
        assertEquals("nobody has chosen", 22, store.moodReminderHour)
        val told = mutableListOf<Int>()
        store.onMoodReminderHourChanged = { told += MoodReminderPrefStore.hour(defaults) }
        store.setMoodReminderHour(20)
        assertEquals(listOf(20), told)
        assertEquals(20, store.moodReminderHour)
        assertNull(store.error)
        assertEquals("""{"mood":{"reminderHour":20}}""", server.requests.single().body?.utf8())
    }

    @Test
    fun `without the server the hour stays, and the page says what happened`() = onMain {
        server.answer = { Answer.refusal(422, "notifications.refused") }
        val store = store()
        store.setMoodReminderHour(19)
        assertEquals(19, store.moodReminderHour)
        assertEquals(19, MoodReminderPrefStore.hour(defaults))
        assertNotNull(store.error)
        store.clearOnLogout()
        assertEquals(22, store.moodReminderHour)
    }

    @Test
    fun `an hour is one of the day, wherever it comes from`() {
        fun hour(text: String) = hlJson.decodeFromString<AuthNotificationPrefsPayload>(text).moodReminderHour
        assertEquals(19, hour("""{"mood":{"reminderHour":19}}"""))
        assertEquals(23, hour("""{"mood":{"reminderHour":99}}"""))
        assertNull("an older server", hour("{}"))
        MoodReminderPrefStore.setHour(99, defaults)
        assertEquals(23, MoodReminderPrefStore.hour(defaults))
        MoodReminderPrefStore.setHour(0, defaults)
        assertEquals("midnight is an hour, too", 0, MoodReminderPrefStore.hour(defaults))
    }
}
