package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Choosing a time that is not allowed, and a day that is years away. */
class DatePickerTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var chosen: Instant by mutableStateOf(MOMENT.minusSeconds(3600))

    @Before
    fun germanOnly() = assumeTrue(variant == CaptureVariant.germanLight)

    private val wheels = SemanticsMatcher("a wheel") {
        it.config.getOrElseNullable(SemanticsProperties.ProgressBarRangeInfo) { null }?.let { range -> range != ProgressBarRangeInfo.Indeterminate } == true
    }

    private fun picker(name: String, component: DatePickerComponent, before: ComposeContentTestRule.() -> Unit) = capture(name, before = before) {
        Box(Modifier.fillMaxSize().padding(80.dp)) {
            DatePicker(chosen, { chosen = it }, displayedComponents = setOf(component), latest = MOMENT, zone = ZONE)
        }
    }

    /** The field said "now" and the wheel stood at 14 before. */
    @Test
    fun `a time to come rolls back to now`() {
        picker("date-picker-limit", DatePickerComponent.hourAndMinute) {
            onNode(hasText("09:41") and hasClickAction()).performClick()
            waitForIdle()
            onAllNodes(wheels)[0].performTouchInput { swipe(center, center.copy(y = center.y - 5 * 34.dp.toPx()), durationMillis = 600) }
            waitForIdle()
        }
        assertEquals(MOMENT, chosen)
    }

    @Test
    fun `a tap on a value chooses it`() {
        val before = chosen
        picker("date-picker-tap", DatePickerComponent.hourAndMinute) {
            onNode(hasText("09:41") and hasClickAction()).performClick()
            waitForIdle()
            onAllNodes(wheels)[0].performTouchInput { click(center.copy(y = center.y - 34.dp.toPx())) }
            waitForIdle()
        }
        assertEquals(before.minusSeconds(3600), chosen)
    }

    /** `.datePickerStyle(.graphical)`: the days reach from one margin to the other, and the time has its word at the leading edge. */
    @Test
    fun `an open month takes the width of the page`() {
        val screen = capture("harness-open-month") {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 80.dp)) { GraphicalDatePicker(chosen, { chosen = it }, latest = MOMENT, zone = ZONE) }
        }
        // The months beside it are laid out already, outside of the window.
        val days = screen.texts.filter { it.text.toIntOrNull() in 1..30 && it.frame.x in 0.0..screen.width.toDouble() }
        // Seven columns: the middle of the first and of the last is half a column from the margin.
        val column = (screen.width - 32) / 7.0
        assertEquals(16 + column / 2, days.minOf { it.frame.x + it.frame.width / 2 }, 2.0)
        assertEquals(screen.width - 16 - column / 2, days.maxOf { it.frame.x + it.frame.width / 2 }, 2.0)
        val time = screen.elements.single { it.label == "Uhrzeit" }.frame
        assertEquals(screen.width - 16.0, time.x + time.width, 1.0)
        val word = screen.texts.single { it.text == "Uhrzeit" }.frame
        assertEquals(16.0, word.x, 1.0)
    }

    @Test
    fun `the title leads to a month that is years away`() {
        picker("date-picker-month", DatePickerComponent.date) {
            onNode(hasText("30. Nov. 2026") and hasClickAction()).performClick()
            waitForIdle()
            onNode(hasText("November 2026") and hasClickAction()).performClick()
            waitForIdle()
            // The year is the second wheel, and the last value is this year.
            val years = onAllNodes(wheels)[1]
            val last = years.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].range.endInclusive
            years.performSemanticsAction(SemanticsActions.SetProgress) { it(last - 3) }
            waitForIdle()
            onNode(hasText("November 2023") and hasClickAction()).performClick()
            waitForIdle()
            onNode(hasText("7") and hasClickAction()).performClick()
            waitForIdle()
        }
        assertEquals("2023-11-07", chosen.atZone(ZONE).toLocalDate().toString())
    }
}
