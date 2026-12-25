package dev.healthlog.android.screens.medications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLChartLegend
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLHeatmapEmptyMark
import dev.healthlog.android.designsystem.HLHeatmapGrid
import dev.healthlog.android.designsystem.HLHeatmapMetrics
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ResizableImage
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ComplianceDay
import dev.healthlog.android.stores.ComplianceHeatmapWeeks
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.observedDisplayFirstWeekday
import java.time.Instant
import java.time.ZoneId

/** The adherence of all medications, one mark per day over the weeks the settings name. Nothing at all before there is a course of three months to show. */
@Composable
fun ComplianceHeatmapSection(days: List<ComplianceDay>, window: ComplianceHeatmapWeeks) {
    if (!ComplianceHeatmapSection.isShown(days)) return
    val now = HLClock.now()
    val firstWeekday = HLWeekStart.observedDisplayFirstWeekday(fallback = 2)
    val weeks = window.rawValue
    val shown = remember(days, weeks, firstWeekday) { ComplianceHeatmapSection.days(days, weeks, now, ProfileDay.timeZone, firstWeekday) }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        HLAdaptiveStack { row ->
            Text(
                localizedString(ComplianceHeatmapSection.titleKey(window)), (row?.run { Modifier.weight(1f).alignByBaseline() } ?: Modifier).semantics { heading() },
                font = HLRowTitle.font, foregroundStyle = HLText.primary,
            )
            ComplianceHeatmapSection.meanRate(shown)?.let {
                Text("${HLNumberFormat.percentFraction(it)} Ø", HLTextRole.rowSubtitle, row?.run { Modifier.alignByBaseline() } ?: Modifier)
            }
        }
        if (ComplianceHeatmapSection.hasNoDoses(shown)) {
            HLEmptyNote(localizedString("Once you log medications and acknowledge reminders, your %lld-week compliance history appears here.", weeks))
        } else {
            HLHeatmapGrid(weeks, firstWeekday) { row, column ->
                val day = ComplianceHeatmapSection.day(row, column, weeks, shown, now, ProfileDay.timeZone, firstWeekday)
                val status = ComplianceStatusPalette.status(`for` = day)
                val spoken = day?.let(ComplianceHeatmapSection::accessibilityLabel).orEmpty()
                val mark = Modifier.clearAndSetSemantics { if (spoken.isNotEmpty()) contentDescription = spoken }
                if (status == ComplianceStatusPalette.Status.none) HLHeatmapEmptyMark(mark) else ComplianceStatusMark(status, mark.fillMaxSize())
            }
            HLChartLegend(
                ComplianceStatusPalette.legendStatuses.map { status ->
                    HLChartLegend.Item(HLChartLegend.Mark.Custom { Box(Modifier.padding(HLSpace.xs)) { ComplianceStatusMark(status, Modifier.fillMaxSize()) } }, localizedString(ComplianceStatusPalette.legendLabel(`for` = status)))
                },
                Modifier.padding(top = HLSpace.xxs).clearAndSetSemantics {},
            )
        }
    }
}

object ComplianceHeatmapSection {
    /** Fewer days than this read as a few stray dots. */
    const val minHistoryDays = 90

    /** Whether there is a course to show; the card around it stands only then. */
    fun isShown(days: List<ComplianceDay>): Boolean = hasEnoughHistory(`in` = days, now = HLClock.now())

    fun titleKey(window: ComplianceHeatmapWeeks): String = when (window) {
        ComplianceHeatmapWeeks.four -> "Compliance — 4 weeks"
        ComplianceHeatmapWeeks.eight -> "Compliance — 8 weeks"
        ComplianceHeatmapWeeks.twelve -> "Compliance — 12 weeks"
        ComplianceHeatmapWeeks.twentySix -> "Compliance — 26 weeks"
    }

    fun hasEnoughHistory(`in`: List<ComplianceDay>, now: Instant): Boolean =
        HLHeatmapMetrics.hasEnoughHistory(oldest = `in`.filter { it.scheduled > 0 || it.taken > 0 }.minOfOrNull { it.date }, minimumDays = minHistoryDays, now = now)

    /** Those the grid draws: its title and its mean speak of them and of no other. */
    fun days(days: List<ComplianceDay>, inWeeks: Int, now: Instant, timeZone: ZoneId, firstWeekday: Int = 2): List<ComplianceDay> {
        val first = HLHeatmapMetrics.date(row = 0, column = 0, weeks = inWeeks, now = now, calendar = ProfileDay.calendar(`in` = timeZone), firstWeekday = firstWeekday) ?: return days
        val shown = ProfileDay.key(`for` = first, timeZone = timeZone)..ProfileDay.key(`for` = now, timeZone = timeZone)
        return days.filter { ProfileDay.key(ofAnchor = it.date) in shown }
    }

    fun hasNoDoses(days: List<ComplianceDay>): Boolean = days.none { it.scheduled > 0 || it.taken > 0 }

    /** The day of the profile under a cell; a day still ahead has none. */
    fun day(forRow: Int, column: Int, weeks: Int, `in`: List<ComplianceDay>, now: Instant, timeZone: ZoneId, firstWeekday: Int = 2): ComplianceDay? {
        val date = HLHeatmapMetrics.date(forRow, column, weeks, now, ProfileDay.calendar(`in` = timeZone), firstWeekday) ?: return null
        val key = ProfileDay.key(`for` = date, timeZone = timeZone)
        return `in`.firstOrNull { ProfileDay.key(ofAnchor = it.date) == key }
    }

    /** Over the days with a dose; one without does not pull it down. */
    fun meanRate(days: List<ComplianceDay>): Double? = days.mapNotNull { it.scheduledRate }.takeIf { it.isNotEmpty() }?.average()

    fun accessibilityLabel(`for`: ComplianceDay): String = localized(
        "med.heatmap.a11y.cell %@ %lld %@", HLDateFormat.dayMonth(`for`.date, calendar = Calendar.utc), HLNumberFormat.percentValue(ofFraction = `for`.rate), localized(statusWord(`for`)),
    )

    private fun statusWord(day: ComplianceDay): String = when (ComplianceStatusPalette.status(`for` = day)) {
        ComplianceStatusPalette.Status.none -> "med.heatmap.status.none"
        ComplianceStatusPalette.Status.taken -> "med.heatmap.status.taken"
        ComplianceStatusPalette.Status.missed -> "med.heatmap.status.missed"
        ComplianceStatusPalette.Status.partial -> "med.heatmap.status.partial"
    }
}

fun ComplianceStatusPalette.status(`for`: ComplianceDay?): ComplianceStatusPalette.Status = when {
    `for` == null || `for`.scheduled <= 0 -> ComplianceStatusPalette.Status.none
    `for`.taken >= `for`.scheduled -> ComplianceStatusPalette.Status.taken
    `for`.taken == 0 -> ComplianceStatusPalette.Status.missed
    else -> ComplianceStatusPalette.Status.partial
}

@Composable
fun ComplianceStatusPalette.color(`for`: ComplianceStatusPalette.Status): Color = when (`for`) {
    ComplianceStatusPalette.Status.none -> HLHeatmapMetrics.emptyFill
    ComplianceStatusPalette.Status.taken -> HLColor.statusOK
    ComplianceStatusPalette.Status.partial -> HLColor.statusWarn
    ComplianceStatusPalette.Status.missed -> HLColor.statusBad
}

// inlined: neutral: HLHeatmapMetrics.emptyFill
// inlined: windowOption, weeks, shownDays, rateLabel, formatted, legend, cell: the section above
// omitted: differentiateWithoutColor: Android has no such setting, so a partial and a missed day always carry their own shape
// omitted: showsTitle, onSelectDay, Double-tap to open: nothing in build 365 shows the grid without its title or opens a day of it
// inlined: hlHeadingLine: the head of the section above
// omitted: t_double_tap_to_open_8177: TalkBack says so by itself
