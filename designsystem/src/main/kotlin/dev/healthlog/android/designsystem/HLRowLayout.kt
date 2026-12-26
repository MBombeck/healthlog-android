package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutIdParentData
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/** What a row shows at its trailing edge to say what a tap does. The row draws the glyph; a caller only names the promise. */
sealed interface HLRowIndicator {
    /** Nothing happens on a tap, or the trailing control speaks for itself. */
    data object Hidden : HLRowIndicator

    /** The row pushes a page. */
    data object Disclosure : HLRowIndicator

    /** The row does something else and the symbol says what. */
    data class Symbol(val name: String) : HLRowIndicator

    /** The row opens or closes content under it; the chevron turns down while it is open. */
    data class Expand(val expanded: Boolean) : HLRowIndicator

    companion object {
        /** The symbol of a row that leaves the app. */
        const val externalSymbol = "arrow.up.right"
    }
}

/** The published measures of a row, for hosts that have to line up with it. */
object HLRowMetrics {
    val minHeight: Dp = HLLayout.rowMinHeight

    /** Gap between the leading symbol, the text and the trailing slot. */
    val gap: Dp = HLLayout.rowGap

    /** Vertical gap between a title and its subtitle. */
    val labelSpacing: Dp = HLSpace.xxs

    /** Width of the slot every trailing glyph stands in, at the text size "Large", so values end on one line. */
    val indicatorSlot: Dp = HLIconSize.md

    /** Gap between the value and the glyph slot. */
    val indicatorGap: Dp = HLSpace.sm

    /** How far from the row's trailing edge its value ends. One number for every kind of glyph. */
    fun valueTrailingInset(indicator: HLRowIndicator, groupHasIndicator: Boolean, slot: Dp = indicatorSlot): Dp =
        if (indicator != HLRowIndicator.Hidden || groupHasIndicator) indicatorGap + slot else 0.dp
}

// omitted: HLRowIndicatorPresenceKey: the rows tell HLRowGroup themselves

/** The rows of one card. When one of them shows a trailing glyph, all keep its slot. */
class HLRowGroup {
    private var rowsWithIndicator by mutableIntStateOf(0)
    val hasIndicator: Boolean get() = rowsWithIndicator > 0

    @Composable
    internal fun Announce(indicator: HLRowIndicator) {
        val shows = indicator != HLRowIndicator.Hidden
        DisposableEffect(shows) {
            if (shows) rowsWithIndicator += 1
            onDispose { if (shows) rowsWithIndicator -= 1 }
        }
    }
}

// omitted: hlRowGroupHasIndicator: LocalHlRowGroup.current?.hasIndicator
internal val LocalHlRowGroup = compositionLocalOf<HLRowGroup?> { null }

/** `.hlRowGroup()`: makes the rows inside one group for the value line. `HLCard(layout = rows)` applies it. */
@Composable
internal fun HlRowGroup(content: @Composable () -> Unit) {
    val group = remember { HLRowGroup() }
    CompositionLocalProvider(LocalHlRowGroup provides group, content = content)
}

/** The vertical alignments SwiftUI's stacks know. */
enum class VerticalAlignment { top, center, firstTextBaseline }

/** How one row family bends the shared grid. Screens cannot set any of this. */
data class HLRowConfiguration(
    val titleStyle: TitleStyle = TitleStyle.title,
    val titleTint: Color = HLText.primary,
    val indicatorTint: Color = HLText.tertiary,
    val alignment: VerticalAlignment = VerticalAlignment.center,
    val stacking: Stacking = Stacking.accessibilitySizes,
    val trailingFit: TrailingFit = TrailingFit.shared,
    val minHeight: Dp? = HLRowMetrics.minHeight,
    /** A list row keeps to one line for the title and two for the detail. An explanation wraps at every size. */
    val limitsLines: Boolean = true,
    /** Whether the row keeps the glyph slot of its group although it shows no glyph. */
    val keepsValueLine: Boolean = true,
) {
    enum class TitleStyle {
        /** The row's name: medium, one weight under its value. */
        title,

        /** A sentence next to a symbol: regular weight, secondary ink. */
        statement,
    }

    enum class Stacking {
        never,

        /** The trailing slot moves under the title at accessibility sizes. */
        accessibilitySizes,

        /** As above from XXL on, and below that whenever a title without a subtitle does not fit beside the trailing slot. */
        whenTight,

        /** The trailing slot stands under the text at every size: the text is what the reader came for and keeps the full width. */
        always,
    }

    enum class TrailingFit {
        /** Text and trailing slot share the width (a value text may shorten). */
        shared,

        /** The trailing slot keeps its own width (a pill, a switch). */
        intrinsic,
    }

    companion object {
        /** Symbol, title, value. */
        val standard: HLRowConfiguration get() = HLRowConfiguration()

        /** A row that is itself the button. */
        fun action(titleTint: Color, indicatorTint: Color) = HLRowConfiguration(
            titleTint = titleTint,
            indicatorTint = indicatorTint,
            stacking = Stacking.whenTight,
            trailingFit = TrailingFit.intrinsic,
        )

        /** A row that ends in a switch. */
        val toggle: HLRowConfiguration
            get() = HLRowConfiguration(stacking = Stacking.never, trailingFit = TrailingFit.intrinsic, limitsLines = false, keepsValueLine = false)

        /** Label and figure of a table of facts. Not a control, so it keeps the height of its text. */
        val stat: HLRowConfiguration get() = HLRowConfiguration(alignment = VerticalAlignment.firstTextBaseline, minHeight = null)

        /** A sentence beside a symbol. */
        val statement: HLRowConfiguration
            get() = HLRowConfiguration(
                titleStyle = TitleStyle.statement,
                titleTint = HLText.secondary,
                alignment = VerticalAlignment.top,
                stacking = Stacking.never,
                trailingFit = TrailingFit.intrinsic,
                minHeight = null,
                limitsLines = false,
                keepsValueLine = false,
            )
    }
}

/**
 * The shared grid of every row: leading symbol, title with optional subtitle,
 * trailing slot, indicator. The row families are built on it. An empty slot is
 * null.
 */
@Composable
fun HLRowLayout(
    title: String,
    modifier: Modifier = Modifier,
    /** A `String`, or an `AnnotatedString` where a part of the line has a colour of its own. */
    subtitle: CharSequence? = null,
    indicator: HLRowIndicator = HLRowIndicator.Hidden,
    configuration: HLRowConfiguration = HLRowConfiguration.standard,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = HLRowLayout(spoken(title, LocalSpokenLanguage.current), modifier, subtitle?.let { it as? AnnotatedString ?: spoken(it.toString(), LocalSpokenLanguage.current) }, indicator, configuration, leading, trailing)

/** The same with words set off inside the labels, as the search does with what it found. */
@Composable
fun HLRowLayout(
    title: AnnotatedString,
    modifier: Modifier = Modifier,
    subtitle: AnnotatedString? = null,
    indicator: HLRowIndicator = HLRowIndicator.Hidden,
    configuration: HLRowConfiguration = HLRowConfiguration.standard,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val typeSize = LocalDynamicTypeSize.current
    LocalHlRowGroup.current?.Announce(indicator)
    val row = HLRowParts(title, subtitle, indicator, configuration, leading, trailing)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = configuration.minHeight ?: 0.dp)
            .hlCombinedChildren(),
        contentAlignment = Alignment.CenterStart,
    ) {
        when (configuration.stacking) {
            HLRowConfiguration.Stacking.never -> row.sideBySide(titleOnOneLine = false)
            HLRowConfiguration.Stacking.accessibilitySizes ->
                if (typeSize.isAccessibilitySize) row.stacked() else row.sideBySide(titleOnOneLine = false)
            HLRowConfiguration.Stacking.whenTight -> when {
                typeSize >= DynamicTypeSize.xxLarge -> row.stacked()
                // A short name beside a pill stays on one line; a long one gives the pill its own line.
                subtitle == null -> ViewThatFits(forms = listOf<@Composable () -> Unit>({ row.sideBySide(titleOnOneLine = true) }, { row.stacked() }))
                else -> row.sideBySide(titleOnOneLine = false)
            }
            HLRowConfiguration.Stacking.always -> row.stacked()
        }
    }
}

/** What a row is made of. Its private subviews are the extensions below, in the Swift order. */
private class HLRowParts(
    val title: AnnotatedString,
    val subtitle: AnnotatedString?,
    val indicator: HLRowIndicator,
    val configuration: HLRowConfiguration,
    val leading: (@Composable () -> Unit)?,
    val trailing: (@Composable () -> Unit)?,
)

@Composable
private fun HLRowParts.sideBySide(titleOnOneLine: Boolean) {
    val slot = scaledMetric(HLRowMetrics.indicatorSlot, relativeTo = Font.TextStyle.footnote)
    val showsSlot = indicator != HLRowIndicator.Hidden || (LocalHlRowGroup.current?.hasIndicator == true && configuration.keepsValueLine)
    Layout(
        content = {
            leading?.let { Box(Modifier.layoutId(Slot.leading)) { it() } }
            Box(Modifier.layoutId(Slot.labels)) { labels() }
            trailing?.let { Box(Modifier.layoutId(Slot.trailing), contentAlignment = Alignment.CenterEnd) { it() } }
            // The glyph ends at the row's trailing edge. A row without one keeps the empty slot of its group.
            if (showsSlot) Box(Modifier.layoutId(Slot.indicator).width(slot), contentAlignment = Alignment.CenterEnd) { indicatorGlyph() }
        },
        measurePolicy = HLRowGrid(configuration.alignment, configuration.trailingFit, titleOnOneLine),
    )
}

/**
 * The trailing slot takes the full width under the text, so nothing is cut
 * when the text is large. At the accessibility sizes the symbol stands above
 * the title as well.
 */
@Composable
private fun HLRowParts.stacked() {
    val accessibility = LocalDynamicTypeSize.current.isAccessibilitySize
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap), verticalAlignment = Alignment.CenterVertically) {
            if (accessibility) {
                Column(Modifier.weight(1f).alignBy(HLRowFirstLine), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    leading?.invoke()
                    labels()
                }
            } else {
                leading?.invoke()
                Box(Modifier.weight(1f)) { labels() }
            }
            if (indicator != HLRowIndicator.Hidden) {
                Box(if (accessibility) Modifier.alignBy { it.measuredHeight / 2 } else Modifier) { indicatorGlyph() }
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun HLRowParts.labels() {
    val typeSize = LocalDynamicTypeSize.current
    val halfCapHeight = HLRowLayoutAlignment.titleCapHeight / 2
    Column(verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
        Text(
            title,
            Modifier.firstLineMiddle(halfCapHeight),
            when (configuration.titleStyle) {
                HLRowConfiguration.TitleStyle.title -> HLRowTitle.font
                HLRowConfiguration.TitleStyle.statement -> Font.hlSubhead
            },
            configuration.titleTint,
            lineLimit = HLRowLineLimits.title(configuration.limitsLines, typeSize),
        )
        if (subtitle != null) {
            Text(subtitle, font = HLTextRole.rowSubtitle.font, foregroundStyle = HLTextRole.rowSubtitle.color, lineLimit = HLRowLineLimits.subtitle(configuration.limitsLines, typeSize))
        }
    }
}

@Composable
private fun HLRowParts.indicatorGlyph() {
    when (indicator) {
        // The empty slot of a row in a group with glyphs holds its width.
        HLRowIndicator.Hidden -> Unit
        HLRowIndicator.Disclosure -> HLDisclosureChevron()
        is HLRowIndicator.Expand -> HLDisclosureChevron(expanded = indicator.expanded)
        is HLRowIndicator.Symbol ->
            Image(indicator.name, Modifier.clearAndSetSemantics {}, Font.hlFootnote.weight(Font.Weight.semibold), configuration.indicatorTint)
    }
}

private enum class Slot { leading, labels, trailing, indicator }

/** `HStack` with a `Spacer` as SwiftUI divides its width, written out: Compose's `Row` measures from left to right. */
private data class HLRowGrid(
    private val alignment: VerticalAlignment,
    private val fit: HLRowConfiguration.TrailingFit,
    private val titleOnOneLine: Boolean,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        fun slot(slot: Slot) = measurables.firstOrNull { it.slotId == slot }
        val gap = HLRowMetrics.gap.roundToPx()
        val loose = Constraints(maxHeight = constraints.maxHeight)
        val leading = slot(Slot.leading)?.measure(loose)?.takeIf { it.width > 0 }
        val indicator = slot(Slot.indicator)?.measure(loose)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else maxIntrinsicWidth(measurables, constraints.maxHeight)
        val taken = (leading?.let { it.width + gap } ?: 0) + (indicator?.let { it.width + HLRowMetrics.indicatorGap.roundToPx() } ?: 0)
        val room = max(0, width - taken)

        val labelsSlot = measurables.first { it.slotId == Slot.labels }
        // An empty one takes no gap. It is measured all the same, or it asks for that again and again, see ViewThatFits.
        val trailingSlot = slot(Slot.trailing)?.let { slot ->
            if (slot.maxIntrinsicWidth(Constraints.Infinity) > 0) slot else null.also { slot.measure(Constraints.fixed(0, 0)) }
        }
        val trailing: Placeable?
        val labels: Placeable
        if (fit == HLRowConfiguration.TrailingFit.intrinsic) {
            // The trailing slot keeps its own size, the text gives way.
            trailing = trailingSlot?.measure(Constraints())
            labels = labelsSlot.measure(loose.copy(maxWidth = max(0, room - (trailing?.let { it.width + gap } ?: 0))))
        } else if (trailingSlot == null) {
            trailing = null
            labels = labelsSlot.measure(loose.copy(maxWidth = room))
        } else {
            // The spacer between the two has a gap on either side.
            val available = max(0, room - 2 * gap - HLSpace.sm.roundToPx())
            val value = trailingSlot.maxIntrinsicWidth(Constraints.Infinity)
            val text = labelsSlot.maxIntrinsicWidth(Constraints.Infinity)
            // Whoever needs less than half gets what it needs, the other one the rest.
            val valueWidth = if (value + text <= available) value else min(value, max(available / 2, available - text))
            trailing = trailingSlot.measure(loose.copy(maxWidth = valueWidth))
            labels = labelsSlot.measure(loose.copy(maxWidth = max(0, available - valueWidth)))
        }

        val children = listOfNotNull(leading, labels, trailing, indicator)
        val baselines = children.associateWith { child -> child[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: child.height }
        val ascent = baselines.values.max()
        val height = if (alignment == VerticalAlignment.firstTextBaseline) {
            ascent + children.maxOf { it.height - baselines.getValue(it) }
        } else {
            children.maxOf { it.height }
        }
        fun top(child: Placeable) = when (alignment) {
            VerticalAlignment.top -> 0
            VerticalAlignment.center -> (height - child.height) / 2
            VerticalAlignment.firstTextBaseline -> ascent - baselines.getValue(child)
        }
        return layout(width, height, mapOf(FirstBaseline to top(labels) + labels[FirstBaseline])) {
            leading?.placeRelative(0, top(leading))
            labels.placeRelative(leading?.let { it.width + gap } ?: 0, top(labels))
            trailing?.placeRelative(width - (indicator?.let { it.width + HLRowMetrics.indicatorGap.roundToPx() } ?: 0) - trailing.width, top(trailing))
            indicator?.placeRelative(width - indicator.width, top(indicator))
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val widths = measurables.associate { (it.slotId as Slot) to it.maxIntrinsicWidth(height) }.filterValues { it > 0 }
        val gaps = (widths.keys - Slot.indicator).size - 1
        val spacer = if (fit == HLRowConfiguration.TrailingFit.shared && Slot.trailing in widths) HLRowMetrics.gap + HLSpace.sm else 0.dp
        val beforeIndicator = if (Slot.indicator in widths) HLRowMetrics.indicatorGap else 0.dp
        return widths.values.sum() + max(0, gaps) * HLRowMetrics.gap.roundToPx() + (spacer + beforeIndicator).roundToPx()
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        if (titleOnOneLine) maxIntrinsicWidth(measurables, height) else measurables.sumOf { it.minIntrinsicWidth(height) }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val others = measurables.filter { it.slotId != Slot.labels }.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) + HLRowMetrics.gap.roundToPx() }
        return measurables.maxOf { it.minIntrinsicHeight(if (it.slotId == Slot.labels) max(0, width - others) else width) }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int = minIntrinsicHeight(measurables, width)
}


private val IntrinsicMeasurable.slotId: Any? get() = (parentData as? LayoutIdParentData)?.layoutId

/** Where the trailing indicator of a row lines up with the text beside it. */
internal object HLRowLayoutAlignment {
    // omitted: indicator, hlRowFirstLine: stacked() chooses between the middle of the row and hlRowFirstLine where it places the glyph

    /** Half of it above the first baseline is the optical middle of the title's first line. */
    val titleCapHeight: Dp
        @Composable
        get() = Font.system(Font.TextStyle.subheadline).shownSize * SAN_FRANCISCO_CAP_HEIGHT
}

internal const val SAN_FRANCISCO_CAP_HEIGHT = 0.7046f

/** The middle of a row title's first line (`hlRowFirstLine`). */
private val HLRowFirstLine = HorizontalAlignmentLine(::min)

private fun Modifier.firstLineMiddle(halfCapHeight: Dp): Modifier = layout { measurable, constraints ->
    val text = measurable.measure(constraints)
    layout(text.width, text.height, mapOf(HLRowFirstLine to text[FirstBaseline] - halfCapHeight.roundToPx())) { text.place(0, 0) }
}

object HLRowTitle {
    /** Font of every row title. */
    val font: Font = Font.hlSubhead.weight(Font.Weight.medium)
}

/** The title of a row on its own, for a picker or a date field that brings the rest of the row. */
@Composable
fun HLRowTitle(title: String, modifier: Modifier = Modifier) = Text(title, modifier, HLRowTitle.font, HLText.primary)

/**
 * Line limits of a row's labels. The title keeps one line so rows line up; the
 * detail may take a second one, because a cut hint hides what the row is for.
 * At the accessibility sizes nothing is cut.
 */
object HLRowLineLimits {
    // omitted: hlRowTitleLines, titleLines: two lines in a list that stands narrow beside its detail on an iPad
    fun title(limitsLines: Boolean, dynamicTypeSize: DynamicTypeSize): Int? = if (limitsLines && !dynamicTypeSize.isAccessibilitySize) 1 else null
    fun subtitle(limitsLines: Boolean, dynamicTypeSize: DynamicTypeSize): Int? = if (limitsLines && !dynamicTypeSize.isAccessibilitySize) 2 else null
}
