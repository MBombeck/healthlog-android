package dev.healthlog.android.screens.mood

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLIconButtonSize
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LazyVGrid
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.background
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.models.MoodTagCategoryDTO
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.stores.MoodTagCatalogStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The tags as tiles, one section for each group: several can be chosen. The rated factors have sliders of their own. */
@Composable
fun MoodTagPicker(catalogStore: MoodTagCatalogStore, selectedKeys: Set<String>, onChange: (Set<String>) -> Unit, modifier: Modifier = Modifier) {
    // Again when the page that manages the tags has gone: what was made there can be chosen at once.
    val isCovered = LocalHlSheetStack.current?.isCovered == true
    LaunchedEffect(isCovered) { if (!isCovered) catalogStore.load() }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
        // A group with rated factors only has no tile.
        for (category in catalogStore.catalog.categories.filter { it.tags.any(::isVisibleBinary) }) {
            key(category.key) {
                CategorySection(category, selectedKeys) { onChange(if (it in selectedKeys) selectedKeys - it else selectedKeys + it) }
            }
        }
    }
}

internal fun isVisibleBinary(tag: MoodTagDTO): Boolean = !tag.isRated

@Composable
private fun CategorySection(category: MoodTagCategoryDTO, selectedKeys: Set<String>, toggle: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
            Image(category.sfSymbol, Modifier.clearAndSetSemantics {}, Font.hlFootnote.weight(Font.Weight.semibold), HLText.tertiary)
            HLCardLabel(category.localizedLabel)
        }
        // At the accessibility sizes the tiles flow as wholes; a column would break their words.
        val flows = LocalDynamicTypeSize.current.isAccessibilitySize
        val tiles = @Composable {
            for (tag in category.tags.filter(::isVisibleBinary)) {
                key(tag.key) {
                    MoodTagTile(tag, category.localizedLabel, selected = tag.key in selectedKeys, if (flows) Modifier.width(IntrinsicSize.Max) else Modifier) { toggle(tag.key) }
                }
            }
        }
        if (flows) {
            HLFlowLayout(spacing = HLSpace.sm, content = tiles)
        } else {
            LazyVGrid(minimum = 76.dp, spacing = HLSpace.sm, content = tiles)
        }
    }
}

/** What a chosen tile looks like, the one of a tag and the one of an icon. */
@Composable
internal fun Modifier.selectableTile(selected: Boolean): Modifier {
    val change = hlAnimation(tween<Color>(180, easing = EaseInOut))
    val fill by animateColorAsState(if (selected) HLAccent.userBrandTint.opacity(0.14) else HLSurface.tertiary, change, label = "tile")
    val edge by animateColorAsState(if (selected) HLAccent.userBrandTint else HLText.tertiary.opacity(0.18), change, label = "edge")
    val shape = RoundedRectangle(HLRadius.md)
    return background({ fill }, shape).strokeBorder({ edge }, if (selected) 1.5.dp else 1.dp, shape)
}

/** The symbol over the name. In one ink: chosen it is darker and has an edge. */
@Composable
fun MoodTagTile(tag: MoodTagDTO, categoryLabel: String, selected: Boolean, modifier: Modifier = Modifier, action: () -> Unit) {
    // A tag alone says little: "Sleep: good".
    val spoken = localizedString("%@: %@", categoryLabel, tag.localizedLabel)
    val hint = localizedString("mood.tagPicker.tile.hint")
    Button(
        action,
        modifier.clearAndSetSemantics {
            contentDescription = spoken
            this.selected = selected
            role = Role.Button
            onClick(hint) { action(); true }
        },
        style = HLPressableButtonStyle.hlRow,
    ) {
        Column(
            Modifier.fillMaxWidth().selectableTile(selected).padding(horizontal = HLSpace.xs, vertical = HLSpace.sm).heightIn(min = 68.dp),
            // At the top: centred, a name of one line would push its symbol down.
            Arrangement.spacedBy(HLSpace.xs, Alignment.Top), Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(26.dp), Alignment.Center) {
                Image(MoodTagSFSymbol.symbolForTag(tag), font = Font.hlIcon(HLIconSize.lg, Font.Weight.regular), foregroundStyle = if (selected) HLAccent.userBrandTint else HLText.primary)
            }
            Text(
                tag.localizedLabel, font = Font.hlCaption, foregroundStyle = if (selected) HLAccent.userBrandTint else HLText.secondary,
                lineLimit = 2, minimumScaleFactor = 0.85f, multilineTextAlignment = TextAlign.Center,
            )
        }
    }
}

internal object MoodRatedFactorRow {
    /**
     * Where a screen reader wants the slider. Of two states it asks for a
     * twentieth more or less, which would round back to the one there is, so
     * there the direction counts.
     */
    fun spokenPosition(target: Double, from: Double, twoState: Boolean): Double = when {
        !twoState || target == from -> target
        target > from -> 1.0
        else -> 0.0
    }
}

/**
 * A rated factor on a slider from bad to good. Untouched it stands in the
 * middle, pale, and is not sent.
 */
@Composable
fun MoodRatedFactorRow(factor: MoodTagDTO, rating: Int?, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val model = MoodRatedFactorScale(factor)
    val isTwoState = factor.scaleMax - factor.scaleMin == 1
    val position = if (rating == null) 0.5 else model.position(forRating = rating)
    fun commit(position: Double) = onChange(model.rating(forPosition = position.coerceIn(0.0, 1.0), twoState = isTwoState))
    val spoken = if (rating == null) localizedString("mood.ratedFactor.notRated") else HLNumberFormat.percent((position * 100).rounded().toInt())
    val haptics = LocalHapticFeedback.current
    OnChange(rating) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }

    Column(
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = factor.localizedLabel
            stateDescription = spoken
            // Up is always better, whichever way the factor counts.
            progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..1f, steps = maxOf(factor.scaleMax - factor.scaleMin - 1, 0))
            setProgress { commit(MoodRatedFactorRow.spokenPosition(it.toDouble(), from = position, isTwoState)); true }
        },
        Arrangement.spacedBy(HLSpace.xs),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
            Image(MoodTagSFSymbol.symbolForTag(factor), font = Font.hlIcon(HLIconSize.md, Font.Weight.regular), foregroundStyle = if (rating == null) HLText.tertiary else HLText.secondary)
            Text(factor.localizedLabel, Modifier.weight(1f), Font.hlSubhead, if (rating == null) HLText.secondary else HLText.primary)
            if (rating == null) Text(localizedString("mood.ratedFactor.notRated"), font = Font.hlCaption2, foregroundStyle = HLText.tertiary)
        }
        RatingSlider(position, isTouched = rating != null, onPosition = ::commit)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(localizedString("mood.ratedFactor.bad"), font = Font.hlCaption2, foregroundStyle = HLText.tertiary)
            Text(localizedString("mood.ratedFactor.good"), font = Font.hlCaption2, foregroundStyle = HLText.tertiary)
        }
    }
}

private val thumb = 26.dp

/** A tap or a finger that moves sideways sets it; one that moves up or down scrolls the page. */
@Composable
private fun RatingSlider(position: Double, isTouched: Boolean, onPosition: (Double) -> Unit) {
    val shown by animateFloatAsState(position.toFloat(), hlAnimation(tween(120, easing = EaseOut)), label = "thumb")
    val set by rememberUpdatedState(onPosition)
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(HLHitTarget.minimum)
            .pointerInput(Unit) {
                fun position(at: Offset): Double {
                    val radius = thumb.toPx() / 2
                    return ((at.x - radius) / (size.width - 2 * radius).coerceAtLeast(1f)).toDouble()
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (start == null) {
                        // Lifted where it was put down: a tap. A finger that went up or down belongs to the page.
                        if (currentEvent.changes.all { it.changedToUp() }) set(position(down.position))
                        return@awaitEachGesture
                    }
                    set(position(start.position))
                    horizontalDrag(start.id) { change ->
                        set(position(change.position))
                        change.consume()
                    }
                }
            }
            .drawBehind {
                val radius = thumb.toPx() / 2
                val line = 6.dp.toPx()
                val middle = size.height / 2
                val x = radius + shown * (size.width - 2 * radius)
                val round = CornerRadius(line / 2)
                drawRoundRect(HLSurface.tertiary, Offset(0f, middle - line / 2), Size(size.width, line), round)
                if (isTouched) drawRoundRect(HLText.primary.opacity(0.85), Offset(0f, middle - line / 2), Size((x - radius).coerceAtLeast(0f), line), round)
                val place = Offset(x, middle)
                if (isTouched) {
                    drawCircle(Brush.radialGradient(0.8f to Color.Black.opacity(0.18), 1f to Color.Transparent, center = place + Offset(0f, 1.dp.toPx()), radius = radius + 3.dp.toPx()), radius + 3.dp.toPx(), place + Offset(0f, 1.dp.toPx()))
                    drawCircle(HLText.primary, radius, place)
                } else {
                    drawCircle(HLSurface.secondary.opacity(0.55), radius, place)
                    drawCircle(HLText.tertiary.opacity(0.4 * 0.55), radius, place, style = Stroke(1.dp.toPx()))
                }
            },
    )
}

/** Tags in the person's own words, for a new entry and for the edit of an old one. */
@Composable
fun MoodFreeTextTagInput(tags: List<String>, onChange: (List<String>) -> Unit, modifier: Modifier = Modifier) {
    var input by rememberSaveable { mutableStateOf("") }
    var result by remember { mutableStateOf<MoodFreeTextTagRules.InsertResult?>(null) }
    val add = {
        val (insertion, updated) = MoodFreeTextTagRules.insert(input, into = tags)
        result = insertion
        if (insertion == MoodFreeTextTagRules.InsertResult.inserted) {
            onChange(updated)
            input = ""
        }
    }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.fillMaxWidth().hlFieldPlate(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            TextField(
                localizedString("mood.tags.free.placeholder"), input,
                { input = it; result = null },
                Modifier.weight(1f).testTag("mood.tags.free.input"),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            HLIconButton("plus", localizedString("mood.tags.free.add"), size = HLIconButtonSize.inline, enabled = input.trimmingWhitespacesAndNewlines().isNotEmpty(), action = add)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            val message = message(result)?.let { localizedString(it) }.orEmpty()
            Text(message, HLTextRole.footnote, Modifier.weight(1f), HLColor.statusBad)
            Text("${tags.size}/${MoodFreeTextTagRules.maximumCount}", HLTextRole.footnote)
        }
        if (tags.isNotEmpty()) {
            HLFlowLayout {
                for (tag in tags) key(tag) { HLChip(tag, isSelected = true, systemImage = "checkmark") { onChange(tags - tag) } }
            }
        }
    }
}

private fun message(result: MoodFreeTextTagRules.InsertResult?): String? = when (result) {
    MoodFreeTextTagRules.InsertResult.duplicate -> "mood.tags.free.duplicate"
    MoodFreeTextTagRules.InsertResult.tooLong -> "mood.tags.free.tooLong"
    MoodFreeTextTagRules.InsertResult.tooMany -> "mood.tags.free.tooMany"
    MoodFreeTextTagRules.InsertResult.inserted, MoodFreeTextTagRules.InsertResult.empty, null -> null
}

// inlined: reduceMotion: hlAnimation
// inlined: adjust, dragIsHorizontal, slider: setProgress for a screen reader, and the slop of the gesture decides the direction
// omitted: focused: nothing puts the focus into the field on iOS either
// inlined: HLHitTarget.minimum 1 of 2: the row is as high as its slider
