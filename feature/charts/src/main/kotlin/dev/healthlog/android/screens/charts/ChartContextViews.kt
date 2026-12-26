package dev.healthlog.android.screens.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.ColorScheme
import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAppearance
import dev.healthlog.android.designsystem.HLChartProxy
import dev.healthlog.android.designsystem.HLChartTints
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLSelectedSurface
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.ChartContextCyclePhase
import dev.healthlog.android.models.ChartContextMarks
import dev.healthlog.android.models.ChartContextWording
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.insights.sub.HypertensionNoticeNote
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.splitOmittingEmpty
import kotlin.math.pow

// What happened around a metric, on its chart: a thin dashed line per change of
// a medication, a faint wash over an illness and, when switched on, the phases
// of the cycle as a ribbon at the floor. Under the plot a row of marks opens them.

object ChartContextChoice {
    /** One choice for every chart on this device, off until switched on. */
    const val showCyclePhasesKey = "hl.chartContext.showCyclePhases"

    /** `@AppStorage(showCyclePhasesKey)`, shared by the card and the full screen. */
    var showCyclePhases: Boolean by mutableStateOf(false)
        private set

    fun refresh(defaults: UserDefaults = UserDefaults.standard) {
        showCyclePhases = defaults.bool(forKey = showCyclePhasesKey)
    }

    fun set(shown: Boolean, defaults: UserDefaults = UserDefaults.standard) {
        defaults.set(shown, forKey = showCyclePhasesKey)
        refresh(defaults)
    }
}

/** The marks inside the plot, drawn before the series. Nothing here is spoken, the rail under the chart reads them out. */
object ChartContextChartContent {
    /** The share of the values the ribbon takes at the floor. */
    const val ribbonShare = 0.035
    internal val lineWidth: Dp = 1.dp
    internal val lineDash: List<Dp> = listOf(2.dp, 3.dp)
    internal const val illnessOpacity = 0.09
    internal const val phaseOpacity = 0.55

    /** On a logarithmic axis a share of its decades, so the ribbon keeps its height. */
    fun ribbonTop(domain: ClosedFloatingPointRange<Double>, useLog: Boolean): Double =
        if (useLog && domain.start > 0) {
            domain.start * (domain.endInclusive / domain.start).pow(ribbonShare)
        } else {
            domain.start + (domain.endInclusive - domain.start) * ribbonShare
        }

    fun DrawScope.draw(proxy: HLChartProxy, marks: ChartContextMarks?, valueDomain: ClosedFloatingPointRange<Double>, colorScheme: ColorScheme = HLAppearance.colorScheme) {
        if (marks == null) return
        for (area in marks.areas) {
            val left = proxy.x(area.range.start)
            drawRect(HLColor.statusWarn.opacity(illnessOpacity), Offset(left, 0f), Size(proxy.x(area.range.endInclusive) - left, size.height))
        }
        for (phase in marks.phases) {
            val left = proxy.x(phase.range.start)
            val top = proxy.y(ribbonTop(valueDomain, useLog = false))
            drawRect(
                CyclePhasePalette.tint(ChartContextCyclePalette.phase(phase.phase), colorScheme).opacity(phaseOpacity),
                Offset(left, top),
                Size(proxy.x(phase.range.endInclusive) - left, proxy.y(valueDomain.start) - top),
            )
        }
        val dashes = PathEffect.dashPathEffect(lineDash.map { it.toPx() }.toFloatArray())
        for (line in marks.lines) {
            val x = proxy.x(line.at)
            drawLine(HLChartTints.seriesMid, Offset(x, 0f), Offset(x, size.height), lineWidth.toPx(), pathEffect = dashes)
        }
    }
    // omitted: lineStyle, body: drawn on the canvas of the chart
}

/** The phase of the server as the palette's, and its name. */
object ChartContextCyclePalette {
    fun phase(phase: ChartContextCyclePhase.Phase): CyclePhasePalette.Phase = when (phase) {
        ChartContextCyclePhase.Phase.menstrual -> CyclePhasePalette.Phase.menstrual
        ChartContextCyclePhase.Phase.follicular -> CyclePhasePalette.Phase.follicular
        ChartContextCyclePhase.Phase.ovulatory -> CyclePhasePalette.Phase.ovulatory
        ChartContextCyclePhase.Phase.luteal -> CyclePhasePalette.Phase.luteal
    }

    fun name(phase: ChartContextCyclePhase.Phase): String = when (phase) {
        ChartContextCyclePhase.Phase.menstrual -> "cycle.phase.menstrual.name"
        ChartContextCyclePhase.Phase.follicular -> "cycle.phase.follicular.name"
        ChartContextCyclePhase.Phase.ovulatory -> "cycle.phase.ovulatory.name"
        ChartContextCyclePhase.Phase.luteal -> "cycle.phase.luteal.name"
    }
}

/** Where the plot sits in the chart. */
data class ChartPlotSpan(val leading: Dp, val width: Dp)
// omitted: hlMeasurePlotSpan: HLChart says where its plot is (onPlotSpan)

object ChartContextParts {
    /** A fingertip: two marks closer than this share one place. */
    val markHitSize: Dp = HLHitTarget.minimum

    /** The visible mark inside it. */
    val markSize: Dp = 24.dp
}

/**
 * What the card shows under its plot about the context: the rail of marks, the
 * detail of the chosen one, the switch for the cycle and its legend. The rail
 * waits for [plot], so no mark jumps into place. [open] answers how to open
 * the page behind a mark, null where the app has none.
 */
@Composable
fun ChartContextParts(marks: ChartContextMarks, plot: ChartPlotSpan?, showCycle: Boolean, onShowCycle: (Boolean) -> Unit, open: (RelatedLink) -> (() -> Unit)?) {
    var selectedID by remember { mutableStateOf<String?>(null) }
    val groups = if (plot == null) emptyList() else marks.groups(plot.width.value.toDouble(), ChartContextParts.markHitSize.value.toDouble())
    // A new window can drop the chosen place; the detail goes with it.
    OnChange(groups.map { it.id }) { _, ids -> if (selectedID != null && selectedID !in ids) selectedID = null }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        if (plot != null && groups.isNotEmpty()) rail(groups, plot, selectedID) { id -> selectedID = if (selectedID == id) null else id }
        AnimatedContent(
            groups.firstOrNull { it.id == selectedID },
            transitionSpec = { fadeIn(quick()) togetherWith fadeOut(quick()) },
            label = "detail",
        ) { group -> if (group != null) ChartContextDetail(group.entries, open) }
        if (marks.hasCycle) cycleSwitch(showCycle, onShowCycle)
    }
}

private fun quick() = tween<Float>(200, easing = EaseInOut)

@Composable
private fun rail(groups: List<ChartContextMarks.Group>, plot: ChartPlotSpan, selectedID: String?, choose: (String) -> Unit) {
    val hasNotices = groups.any { group -> group.entries.any { it.isHypertensionNotice } }
    val label = localizedString(if (hasNotices) "chartContext.listLabelWithNotices" else "chartContext.listLabel")
    Box(Modifier.testTag("chart.context.rail").semantics { contentDescription = label }.fillMaxWidth().height(ChartContextParts.markHitSize)) {
        for (group in groups) {
            key(group.id) {
                Box(Modifier.offset(x = plot.leading + plot.width * group.position.toFloat() - ChartContextParts.markHitSize / 2)) {
                    ChartContextMarkButton(group, isSelected = group.id == selectedID) { choose(group.id) }
                }
            }
        }
    }
}

@Composable
private fun cycleSwitch(showCycle: Boolean, onShowCycle: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLChip(localizedString("chartContext.cyclePhases"), isSelected = showCycle, modifier = Modifier.testTag("chart.context.cycle")) { onShowCycle(!showCycle) }
        AnimatedVisibility(
            showCycle,
            enter = fadeIn(hlAnimation(quick())) + expandVertically(hlAnimation(tween(200, easing = EaseInOut))),
            exit = fadeOut(hlAnimation(quick())) + shrinkVertically(hlAnimation(tween(200, easing = EaseInOut))),
        ) {
            HLFlowLayout(Modifier.testTag("chart.context.cycleLegend"), spacing = HLSpace.sm) {
                for (phase in ChartContextCyclePhase.Phase.entries) ChartContextPhaseLegendItem(phase)
            }
        }
    }
}

/** One place on the rail: a pill, a thermometer or the sign of a watch's notice, or how many marks share it. */
@Composable
private fun ChartContextMarkButton(group: ChartContextMarks.Group, isSelected: Boolean, action: () -> Unit) {
    val onlyIllness = group.entries.all { it.isIllness }
    val symbol = when {
        onlyIllness -> "thermometer.medium"
        group.entries.firstOrNull()?.isHypertensionNotice == true -> "heart.text.square"
        else -> "pills"
    }
    val spoken = ChartContextWording.spoken(group.entries, ::dayText)
    val ink = if (isSelected) HLSelectedSurface.ink else if (onlyIllness) HLColor.statusWarn else HLText.secondary
    Button(
        action,
        Modifier.testTag("chart.context.mark").semantics {
            contentDescription = spoken
            if (isSelected) selected = true
        },
        style = HLPressableButtonStyle(),
    ) {
        Box(Modifier.size(ChartContextParts.markHitSize), Alignment.Center) {
            Box(Modifier.size(ChartContextParts.markSize).background(if (isSelected) HLSelectedSurface.fill else HLSurface.secondary, Circle), Alignment.Center) {
                if (group.entries.size > 1) {
                    // A part of the drawing: it keeps the size of the mark at any text size.
                    Text("${group.entries.size}", Modifier.clearAndSetSemantics {}, Font.hlIcon(HLIconSize.xs).monospacedDigit(), ink)
                } else {
                    Image(symbol, font = Font.hlIcon(HLIconSize.xs), foregroundStyle = ink)
                }
            }
        }
    }
}

/** The marks of the chosen place: the day, what happened, and the page behind it. */
@Composable
fun ChartContextDetail(entries: List<ChartContextMarks.Entry>, open: (RelatedLink) -> (() -> Unit)?) {
    Column(Modifier.testTag("chart.context.detail"), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        for (entry in entries) {
            key(entry.id) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text(dayText(ChartContextWording.day(entry)), HLTextRole.rowSubtitle)
                    Text(ChartContextWording.text(entry, ::dayText), HLTextRole.rowTitle)
                    val link = ChartContextWording.link(entry)
                    val action = link?.let(open)
                    if (link != null && action != null) {
                        val title = localizedString("chartContext.open")
                        HLLinkButton(
                            title,
                            Modifier.testTag("chart.context.open").semantics { contentDescription = "$title, ${link.label}" },
                            systemImage = link.kind.icon,
                            alignment = HLLinkButton.Alignment.leading,
                            action = action,
                        )
                    }
                    if (entry.isHypertensionNotice) HypertensionNoticeNote()
                }
            }
        }
    }
}

/** A day key in the date format of the person, read as that day of the calendar. Swift: `ChartContextDetail.dayText`. */
private fun dayText(key: String): String {
    val parts = key.splitOmittingEmpty('-').mapNotNull { it.swiftInt() }
    if (parts.size != 3 || key.length != 10) return key
    return HLDateFormat.date(Calendar.current.date(parts[0], parts[1], parts[2]), style = HLDateFormat.Style.long)
}

/** A dot in the colour of the phase, and its name. */
@Composable
private fun ChartContextPhaseLegendItem(phase: ChartContextCyclePhase.Phase) {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(CyclePhasePalette.tint(ChartContextCyclePalette.phase(phase), HLAppearance.colorScheme), Circle))
        Text(localizedString(ChartContextCyclePalette.name(phase)), HLTextRole.rowSubtitle)
    }
}
// inlined: RelatedRecordDestination: the caller opens the page of the record, openRecord
