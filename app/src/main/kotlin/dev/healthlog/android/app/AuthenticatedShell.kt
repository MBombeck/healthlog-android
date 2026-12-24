package dev.healthlog.android.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.healthlog.android.components.HealthKitConnectBanner
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLGlassScope
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalScrollsToTop
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ReachabilityBanner
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Tab
import dev.healthlog.android.designsystem.TabPages
import dev.healthlog.android.designsystem.TabView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.screens.capture.CapturePickerSheet
import dev.healthlog.android.screens.insights.InsightsMetricRoutes
import dev.healthlog.android.screens.insights.InsightsMetricScreen
import dev.healthlog.android.screens.insights.InsightsMetricScreenState
import dev.healthlog.android.screens.insights.InsightsMetricServices
import dev.healthlog.android.screens.medications.MedicationIntakeForm
import dev.healthlog.android.screens.medications.MedicationsDestinations
import dev.healthlog.android.screens.medications.MedicationsScreen
import dev.healthlog.android.screens.medications.QuickMarkQueuedBanner
import dev.healthlog.android.screens.notifications.ReminderAccessNotice
import dev.healthlog.android.screens.onboarding.SetupCardHost
import dev.healthlog.android.screens.onboarding.SetupCardReads
import dev.healthlog.android.screens.onboarding.SetupTaskRoute
import dev.healthlog.android.screens.settings.HlMoreDestinations
import dev.healthlog.android.screens.settings.MoreScreen
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.WebAreaScreen
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.screens.settings.sub.AppleHealthIntegrationDetailScreen
import dev.healthlog.android.screens.settings.sub.ServerAccessHeadersScreen
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.AppRouter.TabIdentifier
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.stores.dismissHealthConnectBanner
import dev.healthlog.android.stores.hasDeclinedHealthData
import dev.healthlog.android.stores.openSettings
import dev.healthlog.android.stores.showsHealthConnectBanner
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.observed
import java.time.Instant
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf

object AuthenticatedShell {
    /** The bar as values. [isAction] is no place to be: a tap opens the picker. */
    data class TabDescriptor(val id: TabIdentifier, val titleKey: String, val systemImage: String, val isAction: Boolean)

    /** The entry in the middle, where a thumb reaches it best. */
    val tabDescriptors: List<TabDescriptor> = listOf(
        TabDescriptor(TabIdentifier.home, "Home", "house", isAction = false),
        TabDescriptor(TabIdentifier.meds, "Meds", "pills", isAction = false),
        TabDescriptor(TabIdentifier.measure, "Log", "plus.circle", isAction = true),
        TabDescriptor(TabIdentifier.insights, "Insights", "sparkles", isAction = false),
        TabDescriptor(TabIdentifier.more, "More", "ellipsis", isAction = false),
    )

    /** The medications go with their module, and nobody stays on a tab that is gone. */
    fun tabs(medicationsTab: Boolean): List<TabDescriptor> = tabDescriptors.filter { it.id != TabIdentifier.meds || medicationsTab }

    fun displayedTab(selected: TabIdentifier, medicationsTab: Boolean): TabIdentifier =
        if (selected == TabIdentifier.measure || selected == TabIdentifier.meds && !medicationsTab) TabIdentifier.home else selected
}

/** The `@State` of `AuthenticatedShell`. */
private class AuthenticatedShellState(private val container: AppContainer) {
    val router: AppRouter get() = container.appRouter
    var showCapturePicker by mutableStateOf(false)
    var showIntakeForm by mutableStateOf(false)

    /** A dose from the capture sheet waits for the network. */
    var quickIntakeQueuedAt: Instant? by mutableStateOf(null)
    private var quickIntakeQueuedTask: Job? = null

    fun surfaceQuickIntakeQueuedBanner() {
        quickIntakeQueuedAt = HLClock.now()
        quickIntakeQueuedTask?.cancel()
        quickIntakeQueuedTask = Task {
            delay(3.seconds)
            quickIntakeQueuedAt = null
        }
    }

    /** Chosen in the picker, done once the picker is on its way out. */
    var pendingCaptureAction: CapturePickerSheet.CaptureAction? = null

    /** A tap on the tab in front whose stack is at its root. */
    val scrollsToTop = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun select(tab: TabIdentifier, displayed: TabIdentifier) {
        if (tab == TabIdentifier.measure) {
            showCapturePicker = true
            return
        }
        if (tab == displayed) {
            val path = path(tab)
            if (path.isEmpty()) scrollsToTop.tryEmit(Unit) else path.clear()
        }
        router.selectedTab = tab
    }

    private fun path(tab: TabIdentifier) = when (tab) {
        TabIdentifier.home, TabIdentifier.measure -> router.homePath
        TabIdentifier.meds -> router.medsPath
        TabIdentifier.insights -> router.insightsPath
        TabIdentifier.more -> router.morePath
    }
}

/** The app behind the sign-in: five tabs, each with a stack of its own, and what lies over all of them. */
@Composable
internal fun AuthenticatedShell(container: AppContainer, permissions: PhoneOnboardingPermissions = rememberOnboardingPermissions(container)) {
    val shell = remember(container) { AuthenticatedShellState(container) }
    val medicationsTab = container.moduleGate.isEnabled(ModuleKey.medications)
    val tabs = AuthenticatedShell.tabs(medicationsTab)
    val selection = AuthenticatedShell.displayedTab(shell.router.selectedTab, medicationsTab)
    val healthProgress by healthSyncProgress(container)
    HLGlassScope {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().hlGlassSource()) { Tabs(shell, container, permissions, tabs, selection) }
                // Over the pages, and what they show is blurred behind it.
                ReachabilityBanner(container.backendAvailability.isOnline, Modifier.align(Alignment.TopCenter).statusBarsPadding())
                QueuedNotice(shell.quickIntakeQueuedAt != null, Modifier.align(Alignment.TopCenter))
                AlreadyTakenNotice(container.alreadyTakenNotice.current, Modifier.align(Alignment.TopCenter))
            }
            // `.safeAreaInset(edge: .bottom)`: the bar gives way.
            FirstLoginSyncBanner(container.syncStateStore, healthProgress ?: HealthSyncProgress(), container.defaults)
        }
    }
    CapturePicker(shell, container)
    // Not over the picker or a form: whoever is entering something is not asked in the middle of it.
    if (!shell.showCapturePicker && !shell.showIntakeForm) ReminderPermissionFlow(container)
    AIConsentHost(container)
}

@Composable
private fun Tabs(
    shell: AuthenticatedShellState,
    container: AppContainer,
    permissions: PhoneOnboardingPermissions,
    tabs: List<AuthenticatedShell.TabDescriptor>,
    selection: TabIdentifier,
) = TabView(
    tabs.map { tab ->
        val title = localizedString(tab.titleKey)
        // "Log" says what it does.
        Tab(title, tab.systemImage, tab.id, if (tab.isAction) localizedString("Add measurement") else title)
    },
    selection,
    onSelect = { shell.select(it, displayed = selection) },
) {
    CompositionLocalProvider(LocalScrollsToTop provides shell.scrollsToTop) {
        TabPages(TabIdentifier.entries, selection) { tab -> TabContent(tab, container, permissions, onCapture = { shell.showCapturePicker = true }) }
    }
    UndoSlot(container.undoCoordinator)
}

/** `.transition(.move(edge: .top).combined(with: .opacity))` */
@Composable
private fun TopNotice(isShown: Boolean, modifier: Modifier, content: @Composable () -> Unit) = AnimatedVisibility(
    isShown,
    modifier.statusBarsPadding(),
    enter = slideInVertically(hlAnimation(swiftUISmooth())) { -it } + fadeIn(hlAnimation(swiftUISmooth())),
    exit = slideOutVertically(hlAnimation(swiftUISmooth())) { -it } + fadeOut(hlAnimation(swiftUISmooth())),
) { content() }

/** The page the dose was entered over does not show it: without this nobody learns that it only waits. */
@Composable
private fun QueuedNotice(isShown: Boolean, modifier: Modifier) = TopNotice(isShown, modifier) { QuickMarkQueuedBanner() }

/** The words of the quiet notification of iOS, until this app has notifications. */
@Composable
private fun AlreadyTakenNotice(already: MedicationAlreadyTaken?, modifier: Modifier) {
    // What was said stays while it slides away.
    var last by remember { mutableStateOf(already) }
    if (already != null) last = already
    TopNotice(already != null, modifier) {
        Column(Modifier.padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm).testTag("med.alreadyTaken.notice")) {
            HLCard {
                Text(localizedString("med.already_taken.title"), HLTextRole.rowTitle)
                Text(last?.message.orEmpty(), HLTextRole.rowSubtitle)
            }
        }
    }
}

@Composable
private fun TabContent(tab: TabIdentifier, container: AppContainer, permissions: PhoneOnboardingPermissions, onCapture: () -> Unit) {
    val router = container.appRouter
    val server = container.configuredServer
    val none: @Composable (Any) -> Unit = { error("no page for $it") }
    when (tab) {
        TabIdentifier.home, TabIdentifier.measure ->
            NavigationStack(router.homePath, root = { WebAreaScreen(localizedString("Home"), "house", WebArea.home, server, cards = { HomeNotices(container, permissions, onCapture) }) }, destination = none)
        TabIdentifier.meds ->
            NavigationStack(router.medsPath, root = { MedicationsScreen(container, notice = { ReminderAccessNotice(container) }) }, destination = { MedicationsDestinations(it, container) })
        TabIdentifier.insights ->
            NavigationStack(
                router.insightsPath,
                root = {
                    // On iOS the page of a metric stands in the pager of the tab; until that is here a row leads to the one that is.
                    WebAreaScreen(localizedString("Insights"), "sparkles", WebArea.insights, server) {
                        HLSettingsActionRow(localizedString("Blood pressure"), HLSettingsActionRow.Presents.push, Modifier.testTag("insights.bloodPressure")) {
                            router.insightsPath += MetricKind.bloodPressure
                        }
                    }
                },
                destination = { if (it is MetricKind) MetricPage(it, container) else MedicationsDestinations(it, container, router.insightsPath) },
            )
        TabIdentifier.more -> NavigationStack(
            router.morePath,
            root = { MoreScreen(container) },
            destination = {
                when (it) {
                    SettingsRoute.serverAccessHeaders -> ServerAccessHeadersScreen(container, LocalDismiss.current)
                    SettingsRoute.appleHealthDetail -> HealthConnectPage(container, permissions)
                    else -> HlMoreDestinations(it, container)
                }
            },
        )
    }
}

/** From the integrations. Its questions go to the phone the way the setup puts them. */
@Composable
private fun HealthConnectPage(container: AppContainer, permissions: PhoneOnboardingPermissions) {
    val sync = container.healthSync ?: return
    val connection = permissions.connection
    AppleHealthIntegrationDetailScreen(sync, connection.isRequesting, hasFailed = connection.needsAnAnswer, onConnect = { permissions.reconnectHealth() }, onBack = LocalDismiss.current)
}

/** What stands above the start page of iOS and is here before it: the way to Health Connect for whoever put it off, the setup that is not done, and what keeps the health data from coming. */
@Composable
private fun HomeNotices(container: AppContainer, permissions: PhoneOnboardingPermissions, onCapture: () -> Unit) {
    // Hangs on this page and not on the shell: whoever comes back from a row finds it settled.
    SetupCardReads(container)
    val openURL = LocalUriHandler.current
    val router = container.appRouter
    val server = container.configuredServer
    val progress by healthSyncProgress(container)
    ConnectBanner(container, permissions, progress)
    SetupCardHost(
        container, permissions,
        openWeb = { path -> server.baseURL?.appendingPathComponent(path)?.let { openURL.openUri(it.absoluteString) } },
        openPage = { route ->
            when (route) {
                SetupTaskRoute.Medications -> router.selectedTab = TabIdentifier.meds
                SetupTaskRoute.Capture -> onCapture()
                SetupTaskRoute.Security -> router.openSettings(SettingsRoute.security)
                SetupTaskRoute.AboutMe -> openURL.open(WebArea.profile, server)
                SetupTaskRoute.Integrations -> router.openSettings(SettingsRoute.integrations)
                SetupTaskRoute.Notifications -> router.openSettings(SettingsRoute.notifications)
                SetupTaskRoute.Assistant -> router.openSettings(SettingsRoute.assistant)
                // The host performs these two itself.
                SetupTaskRoute.ResumeFlow, is SetupTaskRoute.Web -> Unit
            }
        },
    )
    progress?.let { HealthSyncNotice(container, permissions, it) }
}

/** Only once it is known that nothing is connected, and not beside a notice that says what is wrong. */
@Composable
private fun ConnectBanner(container: AppContainer, permissions: PhoneOnboardingPermissions, progress: HealthSyncProgress?) {
    val connection = permissions.connection
    var isDismissed by remember { mutableStateOf(false) }
    val isShown = progress != null && progress.problem == null && !isDismissed && container.showsHealthConnectBanner(isConnected = progress.isConnected)
    val isDeclined = progress != null && container.hasDeclinedHealthData(progress)
    HealthKitConnectBanner(
        // The connection is there before the last question is answered. The card waits for that.
        isShown || progress?.problem == null && connection.isRequesting, connection.isRequesting,
        isDeclined = isDeclined,
        hasFailed = connection.needsAnAnswer,
        onConnect = { Task { permissions.reconnectHealth(inSettings = isDeclined) } },
        onDismiss = {
            container.dismissHealthConnectBanner()
            isDismissed = true
        },
    )
}

/** Null until the phone has said how it stands. */
@Composable
private fun healthSyncProgress(container: AppContainer): State<HealthSyncProgress?> =
    remember(container) { container.healthSync?.progress ?: flowOf(HealthSyncProgress()) }.collectAsStateWithLifecycle(null)

@Composable
private fun MetricPage(kind: MetricKind, container: AppContainer) {
    val path = container.appRouter.insightsPath
    val openURL = LocalUriHandler.current
    val server = container.configuredServer
    val state = rememberPageStore("metric") { InsightsMetricScreenState(kind, container.makeChartDetailStore(kind), InsightsMetricServices(container)) }
    InsightsMetricScreen(
        state,
        InsightsMetricRoutes(
            onBack = { path.pop() },
            openMeasurements = { openURL.open(WebArea.measurements, server) },
            openRecord = { link ->
                when (link.kind) {
                    RelatedLink.Kind.medication -> { { path += MedicationDetailRoute(link.recordID) } }
                    RelatedLink.Kind.conditionEpisode -> { { openURL.open(WebArea.illness, server) } }
                    // The chart marks nothing else.
                    else -> null
                }
            },
            measurementsOpenOutside = true,
        ),
    )
}

/** Over the pages and under the sheets, above the bar. */
@Composable
private fun UndoSlot(undo: UndoCoordinator) = HLUndoToastSlot(
    undo.current,
    message = { it.message },
    ttlSeconds = { it.ttl.roundToInt() },
    onUndo = { Task { undo.performUndo() } },
    onDismiss = { undo.dismiss(UndoCoordinator.DismissReason.userDismissed) },
)

/** From `AuthenticatedShell+Capture.swift`. What this app cannot take in yet opens in the browser. */
@Composable
private fun CapturePicker(shell: AuthenticatedShellState, container: AppContainer) {
    val openURL = LocalUriHandler.current
    val gate = container.moduleGate
    OnChange(shell.showCapturePicker) { wasShown, isShown ->
        if (!wasShown || isShown) return@OnChange
        val action = shell.pendingCaptureAction ?: return@OnChange
        shell.pendingCaptureAction = null
        when (val area = webArea(action)) {
            null -> shell.showIntakeForm = true
            else -> openURL.open(area, container.configuredServer)
        }
    }
    Sheet(shell.showCapturePicker, onDismiss = { shell.showCapturePicker = false }) {
        CapturePickerSheet(
            showsSymptomRow = gate.isEnabled(ModuleKey.illness) && takesSymptoms(KnownServerVersion.observed.value),
            showsMedicationRow = gate.isEnabled(ModuleKey.medications),
            showsMoodRow = gate.isEnabled(ModuleKey.mood),
            leavesApp = { webArea(it) != null },
            onSelect = {
                shell.pendingCaptureAction = it
                shell.showCapturePicker = false
            },
        )
    }
    // iOS first lists the doses that are due and has this form behind it. They stand on the first page of the medications too.
    Sheet(shell.showIntakeForm, onDismiss = { shell.showIntakeForm = false }) {
        MedicationIntakeForm(container.medicationsStore, onDone = { outcome ->
            if (outcome is MedicationsStore.WriteOutcome.Queued) shell.surfaceQuickIntakeQueuedBanner()
            shell.showIntakeForm = false
        })
    }
}

/** Null: the app does it itself. */
private fun webArea(of: CapturePickerSheet.CaptureAction): WebArea? = when (of) {
    CapturePickerSheet.CaptureAction.measurement -> WebArea.measurements
    CapturePickerSheet.CaptureAction.medication -> null
    CapturePickerSheet.CaptureAction.mood -> WebArea.mood
    CapturePickerSheet.CaptureAction.symptom -> WebArea.illness
}

/** From `SymptomEventsRepository.swift`. */
private fun takesSymptoms(serverVersion: String?): Boolean = serverVersion != null && ServerVersionInfo(serverVersion).isAtLeast("1.43.4")
