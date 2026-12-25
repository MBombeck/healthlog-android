package dev.healthlog.android.screens.timeline

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFloatingPeriodControl
import dev.healthlog.android.designsystem.HLGlassScope
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLIconButtonStyle
import dev.healthlog.android.designsystem.HLIconMenuButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlNumericChange
import dev.healthlog.android.designsystem.HlSheetPresentation
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.designsystem.swiftUISnappy
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.stores.TimelineSession
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.util.rounded
import kotlinx.coroutines.launch

object TimelineFullChart {
    /** Whether the chosen stretch is named at the foot. At rest the chart is the chart alone; TalkBack keeps it. */
    fun namesChosenPeriod(picked: Boolean, controlsHidden: Boolean, voiceOver: Boolean): Boolean = voiceOver || picked && !controlsHidden

    /** The room the cross and the menu take at the top. */
    val controlsClearance: Dp = HLLayout.iconButton + HLSpace.sm * 2

    /** Kept free above the chart whether the controls stay or step aside, so they never cover a name and the board does not move. */
    val topReserve: Dp = controlsClearance

    /** Between the cross and the menu where the three fit in one row, else at the foot. */
    fun periodOnTop(width: Dp): Boolean = width.value >= TimelineLayoutStyle.boardMinimumWidth

    /** The chart follows a swipe down by half the finger's way. */
    fun pullOffset(pull: Float): Float = maxOf(0f, pull) / 2
}

/** When a swipe down puts the chart away. */
object TimelineDownwardPan {
    /** From here on however slowly. */
    val closingDistance: Dp = 120.dp

    /** A flick closes from a shorter way. */
    val flickDistance: Dp = 24.dp

    /** Points a second. */
    val flickVelocity: Dp = 800.dp

    fun closes(distance: Dp, velocity: Dp): Boolean = distance >= closingDistance || distance >= flickDistance && velocity >= flickVelocity
}

private enum class Control { close, period, choices }

/**
 * The board alone on the whole screen, like the chart at the foot of a hospital
 * bed. Every lane and every line stands on the one screen, and it scrolls only
 * when they cannot get any lower. The controls float and fade after a rest; any
 * touch brings them back. The cross, back and a swipe down close it.
 */
@Composable
fun TimelineFullChart(session: TimelineSession, store: TimelineStore?, units: UnitPreferences, moduleOn: (ModuleKey) -> Boolean) = HLGlassScope {
    val typeSize = LocalDynamicTypeSize.current
    val assistive = rememberAssistiveTechnology()
    val chrome = remember { mutableStateOf(TimelineChromeState()) }
    val frames = remember { mutableStateMapOf<Control, Rect>() }
    val autoHides = TimelineChromeState.autoHidesFullChart(store?.read != null, assistiveTechnology = assistive, accessibilityTextSize = typeSize.isAccessibilitySize)
    TimelineChrome(chrome, autoHides, store)
    HlSheetPresentation(HLSheetSize.Cover)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(HLSurface.primary)
            .timelineTouches(chrome) { TimelineChromeState.isOnPage(it, if (chrome.value.isHidden) emptyList() else frames.values) }
            .testTag("timeline.fullChart")
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val width = maxWidth
        val height = maxHeight
        val periodOnTop = TimelineFullChart.periodOnTop(width)
        Box(Modifier.fillMaxSize().hlGlassSource()) { Chart(store, units, width, height, onClose = session::closeFullChart) }
        val shown = !chrome.value.isHidden
        fun Modifier.measured(control: Control) = onGloballyPositioned { frames[control] = it.boundsInRoot() }
        val fade = hlAnimation(tween<Float>(350, easing = EaseInOut))
        val read = store?.read
        AnimatedVisibility(shown, Modifier.align(Alignment.TopCenter), enter = fadeIn(fade), exit = fadeOut(fade)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = HLLayout.pageMargin).padding(top = HLSpace.sm),
                Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically,
            ) {
                HLIconButton(
                    HLDismissButton.systemImage, HLControlWord.close.text, Modifier.testTag("timeline.fullChart.close").measured(Control.close),
                    style = HLIconButtonStyle.bar, action = session::closeFullChart,
                )
                // The capsule brings room under it for the foot of a page; the same above keeps it level with the cross.
                Box(Modifier.weight(1f), Alignment.Center) {
                    if (periodOnTop && read != null) PeriodControl(store, Modifier.measured(Control.period).padding(top = HLSpace.sm))
                }
                if (read != null) {
                    val wording = TimelineWording(read, units)
                    HLIconMenuButton(
                        "slider.horizontal.3", localizedString("timeline.choices.title"), { TimelineChoicesMenu(store, wording, moduleOn) },
                        Modifier.testTag("timeline.fullChart.choices").measured(Control.choices), style = HLIconButtonStyle.bar,
                    )
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
            val day = store?.summaryDay
            if (read != null && day != null && TimelineFullChart.namesChosenPeriod(picked = store.selectedDay != null, controlsHidden = !shown, voiceOver = assistive)) {
                ChosenPeriod(day, read, store, Modifier.padding(bottom = if (periodOnTop || !shown) HLSpace.sm else 0.dp))
            }
            AnimatedVisibility(shown && !periodOnTop && read != null, enter = fadeIn(fade), exit = fadeOut(fade)) {
                if (store != null) PeriodControl(store, Modifier.measured(Control.period))
            }
        }
    }
}

@Composable
private fun Chart(store: TimelineStore?, units: UnitPreferences, width: Dp, height: Dp, onClose: () -> Unit) {
    // The cross grows with the text, and the room above the chart with it.
    val topReserve = TimelineFullChart.topReserve + HLIconButton.side(scaledMetric(HLLayout.iconButton, relativeTo = Font.TextStyle.title3)) - HLLayout.iconButton
    val read = store?.read
    if (read == null) {
        val isLoading = store != null && (store.phase == TimelineStore.Phase.Idle || store.phase == TimelineStore.Phase.Loading)
        Box(Modifier.fillMaxSize().padding(horizontal = HLLayout.pageMargin).padding(top = topReserve), if (isLoading) Alignment.TopCenter else Alignment.Center) {
            if (isLoading) TimelineSkeleton() else HLEmptyState("exclamationmark.triangle", localizedString("timeline.failed.title"))
        }
        return
    }
    val wording = TimelineWording(read, units)
    val window = store.window
    val today = store.today
    val content = remember(read, window, today, store.values, store.hiddenLanes, units) {
        TimelineBoardContent.make(read, window, today, chosenValues = store.values, hiddenLanes = store.hiddenLanes, wording = wording)
    }
    if (content.isEmpty && TimelineStore.isEmpty(read)) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            HLEmptyState("calendar.day.timeline.left", localizedString("timeline.empty.title"), message = localizedString("timeline.empty.message"))
        }
        return
    }
    val typeSize = LocalDynamicTypeSize.current
    // The board lays itself out from the width it is given, so the same width decides here how the names stand.
    val layout = TimelineFullChartLayout.fit(
        height = height - topReserve,
        style = TimelineLayoutStyle.style(width = (width - HLLayout.pageMargin * 2).value.toDouble(), isAccessibilitySize = typeSize.isAccessibilitySize),
        lanes = content.lanes.map { it.rows.size },
        values = content.values.size,
        typeSize = typeSize,
        lines = TimelineFullChartLayout.TextLines.current(),
        labelColumn = TimelineDensity.forHeight(height).labelColumn,
    )
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val density = LocalDensity.current
    val back = hlAnimation(swiftUISnappy<Float>(visibilityThreshold = 0.5f))
    // Where it scrolls, a swipe down is the scroll and the cross closes.
    val moves = if (layout.scrolls) {
        Modifier.verticalScroll(rememberScrollState())
    } else {
        Modifier.draggable(
            rememberDraggableState { delta -> scope.launch { pull.snapTo(maxOf(0f, pull.value + delta)) } },
            Orientation.Vertical,
            onDragStopped = { velocity ->
                val closes = with(density) { TimelineDownwardPan.closes(distance = pull.value.toDp(), velocity = velocity.toDp()) }
                if (closes) onClose() else pull.animateTo(0f, back)
            },
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(moves)
            .offset { IntOffset(0, if (reduceMotion) 0 else TimelineFullChart.pullOffset(pull.value).toDouble().rounded().toInt()) }
            .padding(horizontal = HLLayout.pageMargin)
            .padding(top = topReserve),
    ) {
        TimelineBoardView(content, store, wording, Modifier.testTag("timeline.fullChart.board").refreshOpacity(store), density = layout.density)
    }
}

@Composable
private fun PeriodControl(store: TimelineStore, modifier: Modifier) = HLFloatingPeriodControl(
    TimelinePeriod.allCases, store.period, store::choose, modifier, accessibilityLabelText = localizedString("timeline.period.label"),
)

/** The chosen stretch by name, the one line of the summary the chart keeps. A label and no control: opaque like a card, never glass. */
@Composable
private fun ChosenPeriod(day: Int, read: TimelineRead, store: TimelineStore, modifier: Modifier) {
    val start = TimelineDay.bucketStart(day, read.bucket)
    HlNumericChange(
        TimelineSummaryCard.title(from = start, bucket = read.bucket),
        modifier
            .padding(horizontal = HLLayout.pageMargin)
            .testTag("timeline.fullChart.period")
            .semantics(mergeDescendants = true) { heading() }
            .timelineSteps(store, start, read.bucket)
            .background(HLSurface.secondary, Capsule)
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm),
    ) { Text(it, HLTextRole.rowTitle, lineLimit = 1, minimumScaleFactor = 0.85f) }
}

/** `.timelineFullChartCover(session:store:fromAcross:)` */
@Composable
fun TimelineFullChartCover(session: TimelineSession, store: TimelineStore?, fromAcross: Boolean, units: UnitPreferences, moduleOn: (ModuleKey) -> Boolean) {
    val isPresented = TimelineSession.presentsFullChart(shown = session.showsFullChart, acrossIsUp = session.showsAcross, fromAcross = fromAcross)
    Sheet(isPresented, onDismiss = session::closeFullChart) { TimelineFullChart(session, store, units, moduleOn) }
}

// omitted: makeUIGestureRecognizer, updateUIGestureRecognizer, makeCoordinator, handleUIGestureRecognizerAction, Coordinator, gestureRecognizerShouldBegin, isDownward, isEnabled, onChange, onEnd: a recogniser of UIKit; draggable knows a movement along its axis by itself
// omitted: shortcut, keyCommands: the keyboard of an iPad; back closes it
// omitted: statusBarHidden: Android shows the bars of the system over an app that draws from edge to edge
// inlined: chart, board, layout, topControls, bottomControls, periodControl, chosenPeriod, frame, TimelineFrameReader, close: one composable each, or in place
// inlined: snappy 0.2: HlNumericChange
// inlined: easeOut 0.2: refreshingOpacity of TimelineScreen
// omitted: timeline_selection_accessibilityhint: TalkBack reads the names of the actions
