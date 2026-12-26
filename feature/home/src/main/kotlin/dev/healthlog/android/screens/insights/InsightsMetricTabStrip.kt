package dev.healthlog.android.screens.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLEdgeFade
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlEdgeFade
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.designsystem.swiftUISnappy
import dev.healthlog.android.models.MetricKind
import kotlinx.coroutines.flow.first

object InsightsMetricTabStrip {
    /** No pill outgrows the screen: the width of the strip less its margins and the pill's own. */
    fun pillTitleMaxWidth(stripWidth: Dp, trailing: Dp = 0.dp): Dp? = (stripWidth - HLSpace.lg * 2 - HLSpace.md * 2 - trailing).takeIf { it > 0.dp }

    /** How far a title may shrink. At the accessibility sizes a long name is wider than the screen. */
    fun pillTitleScale(isAccessibilitySize: Boolean): Float = if (isAccessibilitySize) 0.5f else 0.8f

    /** A screen reader hears the group and, while one of its pages is shown, that page. */
    fun categoryPillAccessibilityLabel(category: InsightsMetricCategory, selection: InsightsTabSelection, members: List<InsightsTabSelection>, hrvShownAs: MetricKind = MetricKind.hrv): String =
        if (selection in members) "${category.label}, ${selection.naming(hrvShownAs).title}" else category.label
}

/** The strip over the pager: a pill for every page, one for each group, and the way to choose them. */
@Composable
fun InsightsMetricTabStrip(
    /** The page the pager shows, or the one a swipe is passing. */
    shown: InsightsTabSelection,
    order: List<InsightsTabSelection>,
    indicator: InsightsStripIndicatorModel,
    /** On every tap, also on the pill of the page that is shown. */
    onPillTap: (InsightsTabSelection) -> Unit,
    onCustomize: () -> Unit,
    modifier: Modifier = Modifier,
    availabilityNote: String? = null,
    /** The measure the page of the variability shows: its pill names that one. */
    hrvShownAs: MetricKind = MetricKind.hrv,
) {
    val entries = remember(order) { InsightsStripEntry.strip(from = order) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    var width by remember { mutableStateOf(0.dp) }
    val frames = remember(entries) { mutableStateOf<List<Rect?>>(List(entries.size) { null }) }
    val chosen = entries.indexOfFirst { it.hosts(shown) }

    OnChange(shown) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    // It moves only when the chosen pill is out of view. The first time it stands there at once.
    val placed = remember { booleanArrayOf(false) }
    LaunchedEffect(chosen, entries) {
        val frame = snapshotFlow { frames.value.getOrNull(chosen).takeIf { scroll.viewportSize > 0 } }.first { it != null } ?: return@LaunchedEffect
        val viewport = scroll.viewportSize.toFloat()
        val target = InsightsStripGeometry.offsetToShow(
            frame.left, frame.right, scroll.value.toFloat(), viewport, viewport + scroll.maxValue, with(density) { InsightsStripGeometry.peek.dp.toPx() },
        )
        val slides = placed[0] && !reduceMotion
        placed[0] = true
        if (target != null) if (slides) scroll.animateScrollTo(target.toInt(), swiftUISnappy(0.25)) else scroll.scrollTo(target.toInt())
    }

    val title = { entry: InsightsStripEntry ->
        when (entry) {
            is InsightsStripEntry.Page -> entry.selection.naming(hrvShownAs).pillTitle
            is InsightsStripEntry.Group -> entry.category.label
        }
    }
    // Only an end that starts or stops being cut composes the strip again, not every step of its way.
    val cut by remember(scroll) {
        derivedStateOf { HLEdgeFade.cutEnds(scroll.value.toFloat(), scroll.viewportSize.toFloat(), (scroll.viewportSize + scroll.maxValue).toFloat()) }
    }
    val (leading, trailing) = cut
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .hlEdgeFade(HLEdgeFade.length, leading, trailing)
            .horizontalScroll(scroll)
            .semantics { isTraversalGroup = true }
            .testTag("insights.tabStrip"),
    ) {
        Row(
            Modifier.padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm),
            Arrangement.spacedBy(HLSpace.sm),
            Alignment.CenterVertically,
        ) {
            entries.forEachIndexed { index, entry ->
                Box(Modifier.onGloballyPositioned { place ->
                    // In the strip's content, around the margins of the row.
                    val frame = place.boundsInParent().translate(with(density) { Offset(HLLayout.pageMargin.toPx(), HLSpace.sm.toPx()) })
                    if (frames.value[index] != frame) frames.value = frames.value.toMutableList().also { it[index] = frame }
                }) {
                    when (entry) {
                        is InsightsStripEntry.Page -> PagePill(entry.selection.naming(hrvShownAs), title(entry), entry.selection == shown, entry.selection.tabStripPillIdentifier, width) { onPillTap(entry.selection) }
                        is InsightsStripEntry.Group -> GroupPill(entry, shown, hrvShownAs, width, onPillTap)
                    }
                }
            }
            CustomizePill(onCustomize)
            if (availabilityNote != null) Text(availabilityNote, HLTextRole.factLabel, Modifier.padding(horizontal = HLSpace.md, vertical = HLSpace.sm), lineLimit = 1)
        }
        val pages = remember(order, entries) { InsightsStripGeometry.entryIndexByPage(order, entries) }
        InsightsStripIndicator(indicator, pages, frames, Modifier.matchParentSize()) {
            for (entry in entries) InsightsPillLabel(title(entry), entry is InsightsStripEntry.Group, width, HLSurface.primary)
        }
    }
}

/** A pill at rest: a recessed well and a hairline. The capsule of the strip lies over the chosen one. */
@Composable
private fun Modifier.pill(): Modifier = this
    .background(HLSurface.tertiary, Capsule)
    .strokeBorder(HLText.tertiary.opacity(0.35), 1.dp, Capsule)
    .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)

@Composable
private fun PagePill(named: InsightsTabSelection, title: String, isSelected: Boolean, identifier: String, stripWidth: Dp, action: () -> Unit) {
    val spoken = named.title
    Button(action, Modifier.testTag(identifier).semantics { selected = isSelected }) {
        Box(Modifier.pill().clearAndSetSemantics { contentDescription = spoken }) { InsightsPillLabel(title, showsChevron = false, stripWidth, HLText.secondary) }
    }
}

/** Opens the list of its pages; the one that is shown carries the check. */
@Composable
private fun GroupPill(entry: InsightsStripEntry.Group, shown: InsightsTabSelection, hrvShownAs: MetricKind, stripWidth: Dp, onPick: (InsightsTabSelection) -> Unit) {
    val spoken = InsightsMetricTabStrip.categoryPillAccessibilityLabel(entry.category, shown, entry.members, hrvShownAs)
    Menu(
        {
            for (member in entry.members) Button(member.naming(hrvShownAs).title, isSelected = member == shown, identifier = member.tabStripPillIdentifier) { onPick(member) }
        },
        Modifier.testTag(entry.category.tabStripPillIdentifier).semantics { selected = shown in entry.members },
    ) {
        Box(Modifier.pill().clearAndSetSemantics { contentDescription = spoken }) { InsightsPillLabel(entry.category.label, showsChevron = true, stripWidth, HLText.secondary) }
    }
}

@Composable
private fun CustomizePill(action: () -> Unit) {
    val label = localizedString("Customize tab strip")
    val hint = localizedString("Reorder or show and hide metrics")
    Button(
        action,
        Modifier.testTag("insights.tabStrip.customize").semantics {
            contentDescription = label
            onClick(hint) { action(); true }
        },
    ) {
        Box(Modifier.pill()) { Image("slider.horizontal.3", Modifier.clearAndSetSemantics {}, Font.hlSubhead.weight(Font.Weight.semibold), HLText.secondary) }
    }
}

// inlined: InsightsSpecialPage, InsightsTabSlug: the file of this name in :core
// inlined: InsightsTabSelection, ordered, categoryContiguous: InsightsTabSelection.kt
// inlined: categoryPillTitle, indicatorLabel, isCategoryActive, stripEntries, stripPill, selectPill, keepChosenPillInView: in the strip above
// inlined: InsightsPillTitleCap, InsightsCappedWidthLayout, InsightsCappedWidthLayout.width: widthIn, which already takes the natural width where that is less
// omitted: slidesToSelection, isOnVisiblePage: there is one strip over all pages, so it is always the one in view
// omitted: cap: the pills grow with the font up to the largest size of the phone
// inlined: dynamicTypeSize, edgeInset, scrollAnchor, shownSelection: values of the composables above
// inlined: isModuleEnabled, orderedSelections: InsightsOrdering
// inlined: context: InsightsStripVisibility.kt
// omitted: InsightsContextStrip: the line of a wide window
// inlined: fadeHeight, position, easeInOut 0.25: InsightsStripVisibility.kt and the indicator
// omitted: reload: Compose reads the kinds again by itself
