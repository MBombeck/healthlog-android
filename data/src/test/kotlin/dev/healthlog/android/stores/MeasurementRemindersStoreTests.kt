package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MeasurementReminderUpdate
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.MeasurementReminderRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of the check-ups: the row of the server after a change, and the old one after a refusal. */
class MeasurementRemindersStoreTests : StoreTest() {
    private fun row(id: String, label: String = "Reminder $id", days: Int = 30, satisfied: Boolean = false) =
        """{"id":"$id","label":"$label","measurementType":"WEIGHT","intervalDays":$days,"rrule":null,"endsOn":null,"origin":"VORSORGE","notifyHour":9,
         "location":null,"nextDueAt":"2027-01-15T08:00:00Z","lastSatisfiedAt":${if (satisfied) "\"2026-12-01T08:00:00Z\"" else null},"enabled":true}"""

    private var rows = listOf(row("r1"), row("r2"))
    private val store by lazy { MeasurementRemindersStore(MeasurementReminderRepository(world.api)) }

    /** [write] is the answer to everything that is no list. */
    private suspend fun loaded(write: () -> Answer) {
        server.answer = { if (it.method == "GET") Answer.data(rows.toString()) else write() }
        store.load()
        assertEquals(listOf("r1", "r2"), store.reminders.map { it.id })
        assertNull(store.error)
    }

    private val refusal = Answer(422, """{"data":null,"error":"invalid"}""")

    @Test
    fun `done takes the row of the server`() = onMain {
        loaded { Answer.data(row("r1", satisfied = true)) }
        assertNull(store.reminders.first().lastSatisfiedAt)
        assertTrue(store.satisfy(id = "r1"))
        assertNotNull(store.reminders.first().lastSatisfiedAt)
        assertNull(store.error)
    }

    @Test
    fun `a change is read again, because the server says when it is due next`() = onMain {
        loaded {
            rows = listOf(row("r1", label = "Yearly checkup", days = 365), row("r2"))
            Answer.data(rows.first())
        }
        assertTrue(store.update(id = "r1", patch = MeasurementReminderUpdate(label = "Yearly checkup", intervalDays = RecordPatchField.Set(365), notifyHour = 8)))
        assertEquals("Yearly checkup" to 365, store.reminders.first().label to store.reminders.first().intervalDays)
        assertNull(store.error)
    }

    @Test
    fun `a deleted one is gone`() = onMain {
        loaded { Answer.data("""{"deleted":true}""") }
        assertTrue(store.delete(id = "r1"))
        assertEquals(listOf("r2"), store.reminders.map { it.id })
    }

    @Test
    fun `what the server refuses leaves the list as it was`() = onMain {
        loaded { refusal }
        val before = store.reminders
        assertFalse(store.satisfy(id = "r1"))
        assertEquals(before, store.reminders)
        assertNotNull(store.error)
        assertFalse(store.update(id = "r1", patch = MeasurementReminderUpdate(label = "x")))
        assertEquals(before, store.reminders)
        assertFalse(store.delete(id = "r1"))
        assertEquals("back in its place", before, store.reminders)
        assertNotNull(store.error)
    }
}
