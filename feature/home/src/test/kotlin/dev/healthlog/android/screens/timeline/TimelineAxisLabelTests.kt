package dev.healthlog.android.screens.timeline

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.screens.RuleTest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names on the axis never touch each other, "today" or an edge. */
class TimelineAxisLabelTests : RuleTest() {
    private val today = TimelineDay.number(year = 2026, month = 11, day = 19)
    private val dataFrom = TimelineDay.number(year = 2023, month = 12, day = 4)

    /** Wider than the font of the axis stands, so the case is the harder one. */
    private val measure: (String) -> Dp = { (it.length * 7).dp }

    private fun plot(window: Int): Pair<Dp, Dp> {
        val content = window.dp - HLLayout.pageMargin * 2
        return if (TimelineLayoutStyle.style(content.value.toDouble()) == TimelineLayoutStyle.stacked) content + HLLayout.pageMargin * 2 to HLLayout.pageMargin
        else TimelineBoardView.boardColumns(content, TimelineDensity.regular).plot to 0.dp
    }

    private fun labels(period: TimelinePeriod, window: Int, locale: String) = plot(window).let { (width, inset) ->
        TimelineAxisLabels.labels(period.window(today, dataFrom), today, width, inset, todayWidth = measure("Vandaag"), locale = Locale.forLanguageTag(locale), measure = measure)
    }

    @Test
    fun `no name touches another, today or an edge`() {
        for (period in TimelinePeriod.allCases) for (window in listOf(390, 466, 744, 1376)) for (locale in listOf("de-DE", "en-US", "nl-NL")) {
            val (width, inset) = plot(window)
            val labels = labels(period, window, locale)
            val case = "$period at $window in $locale: ${labels.map { it.text }}"
            assertTrue(case, labels.size >= if (period == TimelinePeriod.week) 1 else 2)
            val spans = labels.map { (it.x + TimelineAxisLabels.lineInset).let { left -> left..left + measure(it.text) } }
            assertTrue(case, spans.all { it.start >= inset && it.endInclusive <= width })
            assertTrue(case, spans.zipWithNext().all { (left, right) -> left.endInclusive + TimelineAxisLabels.gap <= right.start })
            val now = TimelineAxisLabels.todaySpan(period.window(today, dataFrom), today, width, measure("Vandaag")) ?: continue
            assertTrue(case, now.start >= 0.dp && now.endInclusive <= width)
            assertTrue(case, spans.all { TimelineAxisLabels.isApart(it, now, TimelineAxisLabels.gap) })
        }
    }

    @Test
    fun `on long windows January is named by its year, and every year shows`() {
        for (period in listOf(TimelinePeriod.year, TimelinePeriod.all)) for (window in listOf(744, 1376)) {
            val texts = labels(period, window, "de-DE").map { it.text }
            assertTrue("$texts", "2026" in texts && texts.none { it.startsWith("Jan") })
            if (period == TimelinePeriod.all) assertTrue("$texts", texts.containsAll(listOf("2024", "2025")))
        }
    }

    @Test
    fun `the first month carries its year where it fits`() {
        val window = TimelineWindow(TimelineDay.number(2026, 3, 1), TimelineDay.number(2026, 11, 30))
        val wide = TimelineAxisLabels.labels(window, today, 900.dp, todayWidth = 30.dp, locale = Locale.GERMANY, measure = measure)
        assertTrue("${wide.map { it.text }}", "2026" in wide.first().text)
        assertEquals("2026", TimelineAxisLabels.text(TimelineDay.number(2026, 1, 1), TimelineAxisStep.month, withYear = true, today = today, locale = Locale.GERMANY))
    }
}
