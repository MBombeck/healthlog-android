package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import kotlin.math.roundToInt

/** Where a value stands decides how large it is set. */
enum class HLValueSize {
    /** In a row or a list: the font of every row value. */
    row,

    /** In a cell of a tile grid, under a 12 pt label. */
    compact,

    /** On a tile or as the lead value of a card. */
    tile,

    /** As the one large value at the top of a detail page. */
    hero,
    ;

    /** Font of the number. In a row it is set like the text around it, elsewhere in the rounded face. */
    val numberFont: Font
        get() = when (this) {
            row -> Font.hlSubhead.weight(Font.Weight.semibold)
            compact -> Font.hlMetric(Font.TextStyle.body)
            tile -> Font.hlMetric(Font.TextStyle.title)
            hero -> Font.hlMetric(Font.TextStyle.largeTitle)
        }

    /** Font of the unit, quieter than the number on the same baseline. */
    val unitFont: Font
        get() = when (this) {
            row, tile, hero -> Font.hlSubhead
            compact -> Font.hlCaption
        }
}

/**
 * A value with its unit: the number with digits of equal width, the unit
 * smaller and quieter on the same baseline. A missing value shows the
 * placeholder, which is read as "No data". A line that is too wide shrinks as
 * a whole down to [minimumScaleFactor] before its unit is cut.
 */
@Composable
fun HLValueText(value: Double?, unit: HLUnit, modifier: Modifier = Modifier, size: HLValueSize = HLValueSize.row, fractionDigits: IntRange? = null, minimumScaleFactor: Float = 1f) =
    HLValueText(value?.let { HLValueFormat.parts(it, unit, fractionDigits) }, modifier, size, minimumScaleFactor)

/** Two numbers of one reading: "128/82 mmHg". Swift: `HLValueText(_:_:unit:)`. */
@Composable
fun HLValueText(first: Double?, second: Double?, unit: HLUnit, modifier: Modifier = Modifier, size: HLValueSize = HLValueSize.row, fractionDigits: IntRange? = null) =
    HLValueText(if (first == null || second == null) null else HLValueFormat.pairParts(first, second, unit, fractionDigits), modifier, size)

/** A span between two values: "60 to 100 bpm". Swift: `HLValueText(range:_:unit:)`. */
@Composable
fun HLValueRangeText(lower: Double?, upper: Double?, unit: HLUnit, modifier: Modifier = Modifier, size: HLValueSize = HLValueSize.row, fractionDigits: IntRange? = null) =
    HLValueText(if (lower == null || upper == null) null else HLValueFormat.rangeParts(lower, upper, unit, fractionDigits), modifier, size)

/** A change with its sign: "+1,2 kg". Swift: `HLValueText(delta:unit:)`. */
@Composable
fun HLValueDeltaText(value: Double?, unit: HLUnit, modifier: Modifier = Modifier, size: HLValueSize = HLValueSize.row, fractionDigits: IntRange? = null) =
    HLValueText(value?.let { HLValueFormat.deltaParts(it, unit, fractionDigits) }, modifier, size)

@Composable
fun HLValueText(parts: HLValueParts?, modifier: Modifier = Modifier, size: HLValueSize = HLValueSize.row, minimumScaleFactor: Float = 1f) {
    if (parts == null) {
        val noData = localizedString("No data")
        Text(HLValueFormat.placeholder, modifier.clearAndSetSemantics { contentDescription = noData }, size.numberFont, HLText.tertiary)
        return
    }
    val spoken = modifier.clearAndSetSemantics { contentDescription = parts.joined }
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        // A reading is never cut short. Where number and unit do not fit side by side, the unit moves under it.
        ViewThatFits(spoken, listOf<@Composable () -> Unit>({ Line(parts, size) }, { Stacked(parts, size) }))
    } else {
        Line(parts, size, if (minimumScaleFactor < 1f) spoken.shrinkingTo(minimumScaleFactor) else spoken)
    }
}

/** The line may be laid out wider than there is room, and is drawn smaller by as much. */
private fun Modifier.shrinkingTo(minimum: Float) = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) return@layout measurable.measure(constraints).run { layout(width, height) { place(0, 0) } }
    val room = constraints.maxWidth
    val line = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (room / minimum).toInt()))
    val scale = if (line.width > room) room.toFloat() / line.width else 1f
    layout((line.width * scale).roundToInt().coerceAtLeast(constraints.minWidth), (line.height * scale).roundToInt().coerceAtLeast(constraints.minHeight)) {
        line.placeWithLayer(0, 0) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

@Composable
private fun Line(parts: HLValueParts, size: HLValueSize, modifier: Modifier = Modifier) {
    Row(modifier) {
        if (parts.leading.isNotEmpty()) UnitText(parts.leading, size, Modifier.alignByBaseline())
        HlNumericChange(parts.number, Modifier.alignByBaseline()) { Text(it, font = size.numberFont.monospacedDigit(), foregroundStyle = HLText.primary, lineLimit = 1) }
        if (parts.trailing.isNotEmpty()) UnitText(parts.trailing, size, Modifier.alignByBaseline())
    }
}

@Composable
private fun Stacked(parts: HLValueParts, size: HLValueSize) {
    Column {
        Row {
            if (parts.leading.isNotEmpty()) UnitText(parts.leading, size, Modifier.alignByBaseline())
            Text(parts.number, Modifier.alignByBaseline(), size.numberFont.monospacedDigit(), HLText.primary, lineLimit = 1, minimumScaleFactor = 0.5f)
        }
        // On its own line the unit needs no gap in front of it.
        if (parts.trailing.isNotEmpty()) UnitText(parts.trailing.trim(), size)
    }
}

@Composable
private fun UnitText(text: String, size: HLValueSize, modifier: Modifier = Modifier) = Text(text, modifier, size.unitFont, HLText.secondary, lineLimit = 1)

/**
 * `.hlNumericChange(_:)`: the digits that differ roll to the new value in one
 * beat, downwards when it [countsDown]; the others stand still. With animations
 * turned off the new value stands there at once; iOS names a fade for that case
 * but gives it no animation to run in.
 */
@Composable
fun HlNumericChange(
    text: String,
    modifier: Modifier = Modifier,
    countsDown: Boolean = false,
    fade: FiniteAnimationSpec<Float> = swiftUISnappy(0.3),
    content: @Composable (String) -> Unit,
) {
    val beat = hlAnimation(fade)
    val number = updateTransition(text, label = "number")
    number.AnimatedContent(modifier, transitionSpec = { EnterTransition.None togetherWith ExitTransition.None using SizeTransform(clip = false) }) { side ->
        val share = transition.animateFloat({ beat }, label = "digits") { if (it == EnterExitState.Visible) 1f else 0f }
        val arrives = side == number.targetState
        val other = if (arrives) number.segment.initialState else number.targetState
        CompositionLocalProvider(LocalRollingDigits provides RollingDigits(side, other, share, arrives, countsDown)) { content(side) }
    }
}

// inlined: HLNumericChange: HlNumericChange
