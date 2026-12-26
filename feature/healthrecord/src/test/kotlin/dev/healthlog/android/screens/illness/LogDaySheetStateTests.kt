package dev.healthlog.android.screens.illness

import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.HealthRecordWorld
import java.time.Duration
import java.util.Locale
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form of one day of an illness. What stands in it belongs to that day and to nobody's rounding. */
class LogDaySheetStateTests : HealthRecordTest() {
    private val world by lazy { HealthRecordWorld() }

    @After
    fun letGo() = world.close()

    /** The answer for every day the form asks for. */
    private fun answers(day: String) {
        world.handler = { method, path, _ ->
            when {
                !path.endsWith("/day-logs") -> null
                method == "GET" -> 200 to """{"data":$day,"error":null}"""
                else -> 200 to """{"data":${log(fever = "38.25")},"error":null}"""
            }
        }
    }

    private fun log(fever: String) =
        """{"id":"d","episodeId":"cold","date":"2026-11-30","functionalImpact":1,"feverC":$fever,"symptoms":[],"note":null,"updatedAt":"2026-11-30T08:00:00.000Z"}"""

    private suspend fun open() = LogDaySheetState(world.container.illnessStore, "cold", UnitPreferences()).also { it.prefill() }

    private fun sent() = world.asked.single { it.method == "POST" }.body

    @Test
    fun `a fever nobody touched goes back as it is stored`() = onMain {
        answers(log(fever = "38.256"))
        val state = open()
        assertEquals("38.26", state.feverText)
        assertTrue(state.save(onSaved = null))
        assertTrue(sent(), "\"feverC\":38.256" in sent())
    }

    @Test
    fun `a fever that is typed is the one that is typed, with a point too`() = onMain {
        answers(log(fever = "38.256"))
        val state = open()
        state.feverText = "39.5"
        assertTrue(state.save(onSaved = null))
        assertTrue(sent(), "\"feverC\":39.5" in sent())
    }

    /** Nobody has a fever of an eighth, but the field must not make a hundred and twenty-five of it. */
    @Test
    fun `a point behind a zero is a point in German too`() = onMain {
        Locale.setDefault(Locale.GERMANY)
        answers("null")
        val state = open()
        state.hasFever = true
        state.feverText = "0.125"
        assertTrue(state.save(onSaved = null))
        assertFalse(sent(), "125.0" in sent() || ":125" in sent())
    }

    @Test
    fun `another day asks before it takes the place of what was typed`() = onMain {
        answers("null")
        val state = open()
        val today = state.date
        val yesterday = today.minus(Duration.ofDays(1))
        state.note = "Slept all day"
        state.onDate(yesterday)
        assertEquals(yesterday, state.dayLoad.pendingDay)
        assertEquals(today, state.date)
        assertEquals("Slept all day", state.note)

        state.show(yesterday)
        assertEquals(yesterday, state.date)
        repeat(200) { if (state.note.isNotEmpty()) delay(10) }
        assertEquals("", state.note)
        assertFalse(state.isDirty)
    }

    @Test
    fun `a form without input changes its day without a question`() = onMain {
        answers("null")
        val state = open()
        val yesterday = state.date.minus(Duration.ofDays(1))
        state.onDate(yesterday)
        assertNull(state.dayLoad.pendingDay)
        assertEquals(yesterday, state.date)
    }
}
