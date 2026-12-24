package dev.healthlog.android.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutIdParentData
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/** The published measures of the tab header. */
object HLTabHeaderMetrics {
    /** Least height of the title line: the height of an icon button, so the title's top edge is the same with and without actions. */
    val titleLineHeight: Dp = HLLayout.iconButton

    /** How far the title may shrink. From there on the actions move under it. */
    const val minimumTitleScale = 0.8f

    /** Gap between two actions that stand on their own. */
    val actionGap: Dp = HLSpace.sm

    /** The most symbols the group shows; past that the inner ones fold into "More". */
    const val maxVisibleActions = 3

    /** Gap between the title and the actions beside it. */
    val titleActionGap: Dp = HLSpace.md

    /** Gap between the title and the actions under it. */
    val stackedGap: Dp = HLSpace.sm

    /** Gap between the title line and the line under it. */
    val subtitleGap: Dp = HLSpace.xxs

    /** Whether the actions keep the title's line: only while the title, shrunk as far as it may, still fits beside them. */
    fun actionsBesideTitle(width: Int, actionsWidth: Int, longestWordWidth: Int, titleActionGap: Int): Boolean =
        actionsWidth <= 0 || longestWordWidth * minimumTitleScale <= width - actionsWidth - titleActionGap

    /** Whether a word, shrunk as far as it may, fits a line of this width. */
    fun wordFitsLine(wordWidth: Int, width: Int): Boolean = wordWidth * minimumTitleScale <= width

    // omitted: naturalWidth: the layout asks the title itself how wide it is
}

/** How the title of a tab header becomes the words it is set in. */
object HLTabHeaderTitle {
    // omitted: resolved: a title is resolved by the caller

    /** The pieces a title may be broken into. */
    fun words(title: String): List<String> = title.split(Regex("\\s+")).filter { it.isNotEmpty() }
}

/**
 * The head of a tab or of a page built like one: large title, an optional line
 * under it, actions in one glass group beside the title. It is the first
 * element of an [HLPage] and brings no margin of its own.
 *
 * The title stands on one line up to xxxLarge: a little too wide it shrinks to
 * four fifths, still too wide it is cut. When it does not fit beside the
 * actions, they move under it, as they always do in the accessibility sizes,
 * where the title breaks between words.
 */
@Composable
fun HLTabHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleIdentifier: String? = null,
    /** What is read for the title, where the line shows a short form of it. */
    titleAccessibilityLabel: String? = null,
    subtitleAccessibilityLabel: String? = null,
    actions: HLTabHeaderActions = HLTabHeaderActions.none,
) = HLTabHeader(
    title, modifier, subtitle, titleIdentifier, titleAccessibilityLabel, subtitleAccessibilityLabel,
    freeActions = if (actions.items.isEmpty()) null else { { HLTabHeaderActionGroup(actions) } },
)

/** A header with actions of its own making, icon buttons in the style of a bar. */
@Composable
fun HLTabHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleIdentifier: String? = null,
    titleAccessibilityLabel: String? = null,
    subtitleAccessibilityLabel: String? = null,
    freeActions: (@Composable () -> Unit)?,
) {
    val typeSize = LocalDynamicTypeSize.current
    val oneLine = HLHeadingLine.isOneLine(typeSize)
    Layout(
        content = {
            Box(
                Modifier
                    .layoutId(HeaderPart.title)
                    // The words are one text, read as the whole title.
                    .clearAndSetSemantics {
                        text = AnnotatedString(titleAccessibilityLabel ?: title)
                        heading()
                        if (titleIdentifier != null) testTag = titleIdentifier
                    },
            ) { TitleWords(title, oneLine) }
            if (freeActions != null) Box(Modifier.layoutId(HeaderPart.actions)) { HLTabHeaderGlassGroup(freeActions) }
            if (subtitle != null) {
                Text(
                    subtitle,
                    HLTextRole.pageSubtitle,
                    Modifier.layoutId(HeaderPart.subtitle).semantics { if (subtitleAccessibilityLabel != null) contentDescription = subtitleAccessibilityLabel },
                )
            }
        },
        modifier = modifier.fillMaxWidth(),
        measurePolicy = HLTabHeaderLayout(alwaysStacked = typeSize.isAccessibilitySize, wholeTitle = oneLine),
    )
}

@Composable
private fun TitleWords(title: String, oneLine: Boolean) {
    if (oneLine) {
        Text(title, font = Font.hlLargeTitle, foregroundStyle = HLText.primary, lineLimit = 1, minimumScaleFactor = HLTabHeaderMetrics.minimumTitleScale)
    } else {
        // Between words only; a word too wide for the whole line shrinks. (iOS breaks it once at its largest sizes, which do not exist here.)
        HLFlowLayout(spacing = scaledMetric(HLSpace.sm, relativeTo = Font.TextStyle.largeTitle), lineSpacing = 0.dp) {
            for (word in HLTabHeaderTitle.words(title)) {
                Text(word, font = Font.hlLargeTitle, foregroundStyle = HLText.primary, lineLimit = 1, minimumScaleFactor = HLTabHeaderMetrics.minimumTitleScale)
            }
        }
    }
}

/** The one glass surface of a tab header's actions: a capsule as high as an icon button, the symbols side by side in it. */
@Composable
internal fun HLTabHeaderGlassGroup(content: @Composable () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(Modifier.hlGlassEffect(interactionSource = interactionSource, fallback = HLColor.backgroundEleva), verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalHlInHeaderActionGroup provides true, content = content)
    }
}

/** `true` inside the glass group of a tab header: an icon button there draws its symbol only (`hlInHeaderActionGroup`). */
internal val LocalHlInHeaderActionGroup = compositionLocalOf { false }

private enum class HeaderPart { title, actions, subtitle }

/**
 * Title and actions side by side while the title fits beside them, else the
 * actions under the title at the trailing edge. A line under the title stays
 * in the title's column beside the actions and follows them when they stand
 * under it.
 */
internal data class HLTabHeaderLayout(private val alwaysStacked: Boolean, private val wholeTitle: Boolean) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        fun part(part: HeaderPart) = measurables.firstOrNull { it.part == part }
        val titleView = part(HeaderPart.title) ?: return layout(0, 0) {}
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else titleView.maxIntrinsicWidth(Constraints.Infinity)
        val actions = part(HeaderPart.actions)?.measure(Constraints())
        val gap = HLTabHeaderMetrics.titleActionGap.roundToPx()
        val lineHeight = HLTabHeaderMetrics.titleLineHeight.roundToPx()
        val beside = actions == null || !alwaysStacked && HLTabHeaderMetrics.actionsBesideTitle(
            width = width,
            actionsWidth = actions.width,
            // On one line the whole title has to fit beside the actions; where it wraps, its longest word.
            longestWordWidth = if (wholeTitle) titleView.maxIntrinsicWidth(Constraints.Infinity) else titleView.minIntrinsicWidth(Constraints.Infinity),
            titleActionGap = gap,
        )
        val column = if (beside) max(0, width - (actions?.let { it.width + gap } ?: 0)) else width
        val title = titleView.measure(Constraints(maxWidth = column))
        val subtitle = part(HeaderPart.subtitle)?.measure(Constraints(maxWidth = column))
        val subtitleGap = HLTabHeaderMetrics.subtitleGap.roundToPx()
        val actionsTop = if (beside) 0 else max(title.height, lineHeight) + HLTabHeaderMetrics.stackedGap.roundToPx()
        val subtitleTop = if (beside) title.height + subtitleGap else actionsTop + actions.height + subtitleGap
        val height = maxOf(title.height, actions?.let { actionsTop + it.height } ?: 0, subtitle?.let { subtitleTop + it.height } ?: 0, lineHeight)
        return layout(width, height) {
            title.placeRelative(0, 0)
            actions?.placeRelative(width - actions.width, actionsTop)
            subtitle?.placeRelative(0, subtitleTop)
        }
    }

    private val IntrinsicMeasurable.part: Any? get() = (parentData as? LayoutIdParentData)?.layoutId
}

// omitted: Frames, size, frames, sizeThatFits, placeSubviews, hasActions, longestWordWidth, alwaysStacked: measured and placed in one pass above
// omitted: HLTabHeaderActionPlacement, inline, bar, hidden, resolved, hlTabHeaderActionPlacement: the bar takes actions in a regular width only; one column here, always beside the title
// omitted: hlTabRootBarActions, hlHeaderBarActions, hlInHeaderActionGroup: see above; LocalHlInHeaderActionGroup
// omitted: hlTabHeaderListRow: a list is a scrolling column here, the header stands in it like on a page

/** Sets an accessibility identifier only when there is one. */
internal fun Modifier.hlOptionalIdentifier(identifier: String?): Modifier = if (identifier == null) this else testTag(identifier)

// omitted: HLOptionalIdentifier: hlOptionalIdentifier
// omitted: HLOptionalAccessibilityLabel, label, identifier: a parameter where it is needed
// omitted: HLGlassEffectContainer: the group of actions is one surface of glass, there is nothing to merge
// omitted: HLLayout.cardGap 0 of 1, HLLayout.rowPitch 0 of 1: the head in a row of a list, see hlTabHeaderListRow
// omitted: pushedBar, placementSizeClass: the actions of a pushed page stand in its bar, HLNavigationPage(actions, pushedHead)
