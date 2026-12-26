package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.testing.AppWords
import java.time.Instant
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a save of the editor names, and what it leaves alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationEditorScreensATests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `a moved time sends the plan and neither category nor class`() {
        val served = served("DIABETES")
        val body = body(draft(served).copy(times = listOf(TimeOfDay(hour = 9, minute = 0))).patch(served))
        assertTrue("category" !in body && "treatmentClass" !in body)
        val rows = body.getValue("schedules").jsonArray.map { it.jsonObject }
        assertEquals("[\"09:00\"]" to "\"FREQ=DAILY\"", "${rows.single()["timesOfDay"]}" to "${rows.single()["rrule"]}")
        assertEquals("false" to "false", "${body["oneShot"]}" to "${body["asNeeded"]}")
    }

    @Test
    fun `once follows the rhythm both ways`() {
        val day = Instant.parse("2026-11-30T09:00:00Z")
        val daily = served()
        assertEquals(true, draft(daily).copy(cadenceKind = CadenceKind.oneShot, startsOn = day, endsOn = day).patch(daily).oneShot)
        val once = served(oneShot = true)
        assertTrue(draft(once).isOneShot)
        assertEquals(false, draft(once).copy(cadenceKind = CadenceKind.daily).patch(once).oneShot)
    }

    @Test
    fun `no end date and an emptied pack size are a null, an untouched one is not named`() {
        val served = served(ends = "2026-12-31", dosesPerUnit = 28)
        val untouched = body(draft(served).patch(served))
        assertTrue("endsOn" !in untouched && "${untouched["dosesPerUnit"]}" == "28")
        assertEquals(JsonNull, body(draft(served).copy(endsOn = null).patch(served))["endsOn"])
        assertEquals(JsonNull, body(draft(served).copy(dosesPerUnitText = "").patch(served))["dosesPerUnit"])
    }
}
