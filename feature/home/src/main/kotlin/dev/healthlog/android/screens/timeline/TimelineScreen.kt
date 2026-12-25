package dev.healthlog.android.screens.timeline

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFloatingPeriodControl
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageActions
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPeriodBar
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.OrientationPolicy
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.rememberTextWidth
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.TimelineDay
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.charts.FullscreenChartOrientation
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.TimelineLifeEvents
import dev.healthlog.android.stores.TimelineSession
import dev.healthlog.android.stores.TimelineStore
import dev.healthlog.android.stores.TimelineTurns
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.Task
import kotlin.math.ceil
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** What the page needs beside its store. */
data class TimelineServices(
    val session: TimelineSession,
    val makeStore: () -> TimelineStore,
    /** The module map's `timeline` key; null until the map has loaded. The page reads unless it is `false`, the server's own answer decides the rest. */
    val moduleOn: Boolean?,
    val isModuleEnabled: (ModuleKey) -> Boolean,
    val enableModule: suspend () -> Boolean,
    val units: UnitPreferences,
    /** The life events are the owner's alone: under a shared record the server refuses them at every level. */
    val ownsRecord: Boolean,
    /** The life event the form stands open for. */
    val editing: MutableState<LifeEventEditTarget?> = mutableStateOf(null),
) {
    companion object {
        fun of(container: AppContainer) = TimelineServices(
            session = container.appRouter.timeline,
            makeStore = container.overview::makeTimelineStore,
            moduleOn = container.moduleGate.modules?.get(ModuleKey.timeline.wireKey),
            isModuleEnabled = container.moduleGate::isEnabled,
            enableModule = { container.moduleGate.setEnabled(ModuleKey.timeline, enabled = true) },
            units = container.settingsStore.unitPreferences,
            ownsRecord = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active == null,
        )
    }
}

/**
 * The record laid out like a chart at the foot of a hospital bed. Conditions and
 * medications with their dose changes on top, every chosen value under them, one
 * time axis for all of it, today marked. A tap (or a press and drag) picks a
 * moment and the card under the board says what that week or month held.
 *
 * The page reads only with the opt-in `timeline` module on; off, it explains
 * itself and offers the switch.
 */
@Composable
fun TimelineScreen(page: TimelineServices, openGap: (TimelineGap.Target) -> Unit, onBack: () -> Unit) {
    val editing = remember { mutableStateOf<LifeEventEditTarget?>(null) }
    val services = page.copy(editing = editing)
    val session = services.session
    val store = session.store
    val moduleOn = services.moduleOn
    var isSwitchingOn by remember { mutableStateOf(false) }
    val switchOn: () -> Unit = {
        Task {
            isSwitchingOn = true
            (session.store ?: services.makeStore().also { session.store = it }).switchOn(services.enableModule)
            isSwitchingOn = false
        }
    }
    val gap: (TimelineGap.Target) -> Unit = { target ->
        session.leaveAcrossForLink()
        openGap(target)
    }
    val configuration = LocalConfiguration.current
    val opensAcross = !OrientationPolicy.isPad(configuration)
    val turns = TimelineAcrossCover.sceneTurns(LocalContext.current)

    HLNavigationPage(onBack = onBack, pushedHead = localizedString("timeline.title"), actions = pageActions(services, inCover = false)) {
        TimelinePage(services, store, isSwitchingOn, switchOn, gap, Modifier.testTag("timeline.screen"))
    }
    TimelineFullChartCover(session, store, fromAcross = false, units = services.units, moduleOn = services.isModuleEnabled)
    Sheet(session.showsAcross, onDismiss = session::closeAcross) { TimelineAcrossCover(services, store, isSwitchingOn, switchOn, gap) }

    // Whether the page reads, not the raw answer: the map arriving with `true` after the page read on null asks for nothing new.
    HlFreshTask(listOf(store?.request, store?.values, TimelineStore.reads(moduleOn), store != null)) {
        val held = session.store
        if (held == null) {
            // The store changes the key, and the run that follows reads.
            session.store = services.makeStore()
            return@HlFreshTask true
        }
        // While two fingers zoom, the window changes many times a second; the read waits until the hand rests.
        if (held.read != null) delay(350.milliseconds)
        held.load(moduleOn)
    }
    LaunchedEffect(moduleOn) {
        // Only the person's own opening turns the phone, never a page mounted again.
        if (!TimelineAcrossCover.opensAcross(moduleOn, compactPhone = opensAcross) || !session.takeOpenRequest()) return@LaunchedEffect
        // A phone that already lies across has the room.
        if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return@LaunchedEffect
        session.turns = turns
        session.openAcross()
    }
    // The X of the full screen leaves the page under it too.
    OnChange(session.closeRequests) { _, _ -> onBack() }
}

/**
 * The page itself, the same on the stack and in the phone's turned full screen:
 * the board, the summary of the chosen period, and the period control. The
 * buttons stand in the bar of whoever shows it.
 */
@Composable
fun TimelinePage(
    services: TimelineServices,
    store: TimelineStore?,
    isSwitchingOn: Boolean,
    switchOn: () -> Unit,
    openGap: (TimelineGap.Target) -> Unit,
    modifier: Modifier = Modifier,
    /** In the turned full screen: held upright it says how to see the whole board. */
    showsRotateHint: Boolean = false,
) = BoxWithConstraints(modifier.fillMaxSize()) {
    val density = TimelineDensity.forHeight(maxHeight)
    val content = @Composable {
        // Edge to edge: the board wants the width.
        HLPage(readable = false) {
            if (TimelinePage.headsItself(density, inCover = showsRotateHint)) HLTabHeader(localizedString("timeline.title"))
            if (store == null) TimelineSkeleton() else Page(services, store, density, isSwitchingOn, switchOn, openGap, showsRotateHint)
        }
    }
    // Held across, the height is too short for a bar over the board: the period stands in the bar at the top.
    if (store != null && TimelinePage.showsPeriodBar(store) && density != TimelineDensity.short) {
        HlPeriodBar(TimelinePeriod.allCases, store.period, store::choose, label = localizedString("timeline.period.label")) { content() }
    } else {
        content()
    }
    // The hints on empty lanes wait for the timeline itself.
    LaunchedEffect(store?.read != null) { if (store?.read != null) store.lifeEvents?.loadGaps() }
    val events = store?.lifeEvents
    if (events != null) {
        Sheet(services.editing.value.takeIf { services.session.showsAcross == showsRotateHint }, onDismiss = { services.editing.value = null }) { target ->
            LifeEventSheet(
                remember(target) {
                    LifeEventSheetState(events, target) {
                        store.load(services.moduleOn)
                        events.loadGaps(again = true)
                    }
                },
            )
        }
    }
}

object TimelinePage {
    /** Not in a window too short for it, where the board needs the height, and not in the turned full screen, whose scaffold names it. */
    fun headsItself(density: TimelineDensity, inCover: Boolean): Boolean = !inCover && density != TimelineDensity.short

    internal fun showsPeriodBar(store: TimelineStore): Boolean = when (store.phase) {
        is TimelineStore.Phase.Loaded -> true
        TimelineStore.Phase.Loading -> store.read != null
        else -> false
    }

    // The page stays under the turned full screen, so each of these buttons stands twice at once.
    fun addIdentifier(inCover: Boolean): String = if (inCover) "timeline.across.addLifeEvent" else "timeline.addLifeEvent"
    fun fullChartIdentifier(inCover: Boolean): String = if (inCover) "timeline.across.fullChart" else "timeline.fullChart.open"
    fun choicesIdentifier(inCover: Boolean): String = if (inCover) "timeline.across.choices" else "timeline.choices"
}

private fun TimelineServices.editsLifeEvents(store: TimelineStore): Boolean = store.lifeEvents != null && ownsRecord

/** A new event stands on the day picked on the board, else on today. */
private fun TimelineServices.addLifeEvent(store: TimelineStore) {
    editing.value = LifeEventEditTarget.New(day = TimelineDay.key(store.selectedDay ?: store.today))
}

/** Which lines and lanes the board shows, the chart alone, and a new life event. */
@Composable
private fun pageActions(services: TimelineServices, inCover: Boolean): HLTabHeaderActions {
    val store = services.session.store
    val read = store?.read ?: return HLTabHeaderActions.none
    val wording = TimelineWording(read, services.units)
    return HLTabHeaderActions(
        listOfNotNull(
            HLTabHeaderAction.settingsMenu(localizedString("timeline.choices.title"), TimelinePage.choicesIdentifier(inCover)) {
                TimelineChoicesMenu(store, wording, services.isModuleEnabled)
            },
            HLTabHeaderAction.fullScreen(localizedString("timeline.fullChart.open"), TimelinePage.fullChartIdentifier(inCover), services.session::openFullChart),
            if (services.editsLifeEvents(store)) {
                HLTabHeaderAction.add(localizedString("lifeEvents.add"), TimelinePage.addIdentifier(inCover)) { services.addLifeEvent(store) }
            } else {
                null
            },
        ),
    )
}

@Composable
private fun Page(
    services: TimelineServices,
    store: TimelineStore,
    density: TimelineDensity,
    isSwitchingOn: Boolean,
    switchOn: () -> Unit,
    openGap: (TimelineGap.Target) -> Unit,
    showsRotateHint: Boolean,
) = when (val phase = store.phase) {
    TimelineStore.Phase.Idle, TimelineStore.Phase.Loading -> TimelineSkeleton()
    TimelineStore.Phase.ModuleOff -> TimelineModuleOffCard(isSwitchingOn, switchOn)
    TimelineStore.Phase.Refused -> HLEmptyState("lock", localizedString("timeline.refused.title"), message = localizedString("timeline.refused.message"))
    TimelineStore.Phase.Failed -> HLEmptyState("exclamationmark.triangle", localizedString("timeline.failed.title")) {
        HLButton(localizedString("timeline.failed.retry"), variant = HLButton.Variant.secondary) { Task { store.load(services.moduleOn) } }
    }
    is TimelineStore.Phase.Loaded -> Loaded(services, phase.read, store, density, openGap, showsRotateHint)
}

@Composable
private fun Loaded(
    services: TimelineServices,
    read: TimelineRead,
    store: TimelineStore,
    density: TimelineDensity,
    openGap: (TimelineGap.Target) -> Unit,
    showsRotateHint: Boolean,
) {
    val wording = TimelineWording(read, services.units)
    val window = store.window
    val today = store.today
    // The rows are made anew only when what they draw changes.
    val content = remember(read, window, today, store.values, store.hiddenLanes, services.units) {
        TimelineBoardContent.make(read, window, today, chosenValues = store.values, hiddenLanes = store.hiddenLanes, wording = wording)
    }
    if (content.isEmpty && TimelineStore.isEmpty(read)) {
        HLEmptyState(
            "calendar.day.timeline.left", localizedString("timeline.empty.title"), message = localizedString("timeline.empty.message"),
            actions = if (store.period == TimelinePeriod.all) {
                null
            } else {
                { HLButton(localizedString("timeline.empty.showAll"), variant = HLButton.Variant.secondary) { store.choose(TimelinePeriod.all) } }
            },
        )
        Gaps(services, store, openGap)
        return
    }
    val isUpright = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    if (showsRotateHint && isUpright) TimelineRotateHint()
    TimelineBoardView(content, store, wording, Modifier.testTag("timeline.board").refreshOpacity(store), density = density)
    TimelineSummaryCard(
        store, read, wording,
        openLifeEvent = if (services.editsLifeEvents(store)) { { services.editing.value = LifeEventEditTarget.Edit(it) } } else null,
    )
    TimelineLegend(
        hasThin = content.values.any { row -> row.track.points.any { it.isThin } },
        hasBridges = content.values.any { it.track.bridges.isNotEmpty() },
        hasRange = content.values.any { it.track.band != null },
    )
    Gaps(services, store, openGap)
}

@Composable
private fun Gaps(services: TimelineServices, store: TimelineStore, openGap: (TimelineGap.Target) -> Unit) {
    val events: TimelineLifeEvents = store.lifeEvents ?: return
    TimelineGapsSection(events.gaps.filter { it != TimelineGap.lifeEventsEmpty || services.editsLifeEvents(store) }) { gap ->
        if (gap.target == TimelineGap.Target.AddLifeEvent) services.addLifeEvent(store) else openGap(gap.target)
    }
}

/** While a new period is on its way the old one stays, a little paler. */
@Composable
internal fun Modifier.refreshOpacity(store: TimelineStore): Modifier {
    val opacity = animateFloatAsState(if (store.isRefreshing) 0.7f else 1f, hlAnimation(tween(200, easing = EaseOut)), label = "refresh")
    // Read while it is drawn, so the board is not put together again for every step of it.
    return graphicsLayer { alpha = opacity.value }
}

/**
 * The phone's turned full screen: upright there is too little room for a chart
 * of years, so the timeline opens across, with the full board and its column of
 * names, and turns back upright when it closes with the X.
 */
@Composable
fun TimelineAcrossCover(
    services: TimelineServices,
    store: TimelineStore?,
    isSwitchingOn: Boolean,
    switchOn: () -> Unit,
    openGap: (TimelineGap.Target) -> Unit,
) {
    val session = services.session
    val chrome = remember { mutableStateOf(TimelineChromeState()) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = TimelineDensity.forHeight(maxHeight)
        val showsPeriod = store != null && TimelinePage.showsPeriodBar(store)
        val autoHides = TimelineChromeState.autoHides(
            density, showsBoard = showsPeriod, assistiveTechnology = rememberAssistiveTechnology(), accessibilityTextSize = LocalDynamicTypeSize.current.isAccessibilitySize,
        )
        TimelineChrome(chrome, autoHides, store)
        val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val barBottom = with(LocalDensity.current) { (status + HLLayout.iconButton + HLSpace.sm).toPx() }
        Box(Modifier.timelineTouches(chrome) { TimelineChromeState.isOnPage(it, if (chrome.value.isHidden) 0f else barBottom) }) {
            HLSheetScaffold(
                localizedString("timeline.title"),
                size = HLSheetSize.Cover,
                closeIdentifier = "timeline.across.close",
                onClose = session::closeAcross,
                showsBar = !chrome.value.isHidden,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                        if (store != null && showsPeriod && density == TimelineDensity.short) {
                            HLFloatingPeriodControl(
                                TimelinePeriod.allCases, store.period, store::choose,
                                Modifier.width(TimelinePeriodBarWidth.minimum(TimelinePeriod.allCases.map { it.label }, TimelinePeriodBarWidth.labelWidth())),
                                accessibilityLabelText = localizedString("timeline.period.label"),
                            )
                        }
                        HLPageActions(pageActions(services, inCover = true))
                    }
                },
            ) { TimelinePage(services, store, isSwitchingOn, switchOn, openGap, showsRotateHint = true) }
        }
    }
    TimelineFullChartCover(session, store, fromAcross = true, units = services.units, moduleOn = services.isModuleEnabled)
}

object TimelineAcrossCover {
    /** The module is not known to be off, and this is a phone. */
    fun opensAcross(moduleOn: Boolean?, compactPhone: Boolean): Boolean = TimelineStore.reads(moduleOn) && compactPhone

    /** How the page turns the phone. Either way across; the lock of the system does not hold it upright, because the person asked for this page. */
    fun sceneTurns(context: Context): TimelineTurns {
        val activity = FullscreenChartOrientation.activity(context) ?: return TimelineTurns.inert
        val allow = FullscreenChartOrientation.policy(activity)
        return TimelineTurns(
            allow = allow,
            requestAcross = { activity.turn(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) },
            requestUpright = { activity.turn(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) },
        )
    }

    private fun Activity.turn(orientation: Int) {
        HLLog.ui.notice("Timeline: turn requested")
        requestedOrientation = orientation
    }
}

/** The page while the opt-in module is off: what the timeline is and the switch to turn it on, in place. */
@Composable
fun TimelineModuleOffCard(isSwitching: Boolean, switchOn: () -> Unit) =
    HLEmptyState("calendar.day.timeline.left", localizedString("timeline.moduleOff.title"), message = localizedString("timeline.moduleOff.message")) {
        HLButton(
            localizedString("timeline.moduleOff.action"), Modifier.testTag("timeline.moduleOff.action"), variant = HLButton.Variant.secondary, isLoading = isSwitching, action = switchOn,
        )
    }

/** The page's first paint: the shape of a board, not a spinner. */
@Composable
fun TimelineSkeleton() {
    val loading = localizedString("timeline.loading")
    HLCard(modifier = Modifier.clearAndSetSemantics { contentDescription = loading }) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLSkeleton(width = 220.dp, height = 14.dp)
            repeat(6) { HLSkeleton(modifier = Modifier.fillMaxWidth(), height = 36.dp) }
        }
    }
}

/** How to read the lines, in one quiet line: hollow points and dashes. */
@Composable
fun TimelineLegend(hasThin: Boolean, hasBridges: Boolean, hasRange: Boolean = false) {
    if (!hasThin && !hasBridges && !hasRange) return
    val ink = HLText.secondary
    Column(Modifier.padding(horizontal = HLSpace.xs), Arrangement.spacedBy(HLSpace.xs)) {
        if (hasThin) LegendLine("timeline.legend.thin") { drawCircle(ink, radius = 3.5.dp.toPx() - 0.625.dp.toPx(), style = Stroke(1.25.dp.toPx())) }
        if (hasRange) {
            LegendLine("timeline.legend.rangeLine") {
                val height = 7.dp.toPx()
                val top = (size.height - height) / 2
                drawRect(ink.opacity(0.12), Offset(0f, top), Size(size.width, height))
                drawRect(ink.opacity(0.5), Offset(0f, top), Size(size.width, 0.5.dp.toPx()))
            }
        }
        if (hasBridges) {
            LegendLine("timeline.legend.bridge") {
                val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                drawLine(ink, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx(), pathEffect = dash)
            }
        }
    }
}

@Composable
private fun LegendLine(text: String, mark: DrawScope.() -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = 14.dp, height = 12.dp), mark)
        Text(localizedString(text), HLTextRole.footnote)
    }

/**
 * The width the period control needs in the bar held across: six equal
 * segments, each as wide as the longest label with its side inset, plus the
 * insets of the capsule. Derived from the labels, so every language keeps its
 * words whole.
 */
object TimelinePeriodBarWidth {
    fun minimum(labels: List<String>, labelWidth: (String) -> Dp): Dp {
        val widest = labels.maxOfOrNull(labelWidth) ?: 0.dp
        val segment = ceil((widest + HLSpace.xs * 2).value).dp
        return segment * labels.size + HLSpace.xs * 2 + HLSpace.lg * 2
    }

    /** A label's width in the chosen segment's face at the reader's text size. */
    @Composable
    fun labelWidth(): (String) -> Dp = rememberTextWidth(Font.hlSubhead.weight(Font.Weight.semibold).monospacedDigit())
}
// omitted: opacity 0 of 1: the button of the keyboard's command
// omitted: sceneTurns.requestRotation, retryWhenAllowed: Android turns when it is told to and says nothing back
// omitted: hlOpensAcross: OrientationPolicy.isPad says whether this is a phone
// omitted: isFront, hlShellPlaceIsFront: the sidebar of the iPad
// omitted: fullChartCommand, offersFullChartCommand: a keyboard shortcut
// omitted: timelinePageTitle: the pushed head of HLNavigationPage
// inlined: resolvedStore, switchOn, loadKey, LoadKey, moduleOn: TimelineScreen and TimelineServices
// inlined: periodBinding, wording: at their one call
// inlined: gapsSection: Gaps
// inlined: SectionRootHeader: the title of HLNavigationPage
