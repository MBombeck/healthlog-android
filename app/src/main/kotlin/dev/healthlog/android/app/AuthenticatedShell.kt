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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.healthlog.android.components.HealthKitConnectBanner
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLGlassScope
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalScrollsToTop
import dev.healthlog.android.designsystem.LocalTopNotice
import dev.healthlog.android.designsystem.LocalVisitSlots
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.ReachabilityBanner
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Tab
import dev.healthlog.android.designsystem.TabPages
import dev.healthlog.android.designsystem.TabView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.VisitSlots
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.hlGlassSource
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.slotAt
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.screens.HealthRecordDestinations
import dev.healthlog.android.screens.HealthRecordDoor
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.MovementDestinations
import dev.healthlog.android.screens.WellbeingDestinations
import dev.healthlog.android.screens.capture.CapturePickerSheet
import dev.healthlog.android.screens.coach.AskCoachSheet
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.cycle.CycleCaptureSheet
import dev.healthlog.android.screens.dashboard.DashboardDoors
import dev.healthlog.android.screens.dashboard.DashboardScreen
import dev.healthlog.android.screens.dashboard.TodayAsksPresentation
import dev.healthlog.android.screens.documents.DocumentDetailScreen
import dev.healthlog.android.screens.documents.DocumentsDestinations
import dev.healthlog.android.screens.documents.EpisodeDocumentsCard
import dev.healthlog.android.screens.documents.LocalDocumentIntake
import dev.healthlog.android.screens.documents.isDocumentsRoute
import dev.healthlog.android.screens.illness.SymptomQuickEntryPage
import dev.healthlog.android.screens.imaging.ImagingDestinations
import dev.healthlog.android.screens.imaging.isImagingRoute
import dev.healthlog.android.screens.insights.InsightsPageRoute
import dev.healthlog.android.screens.insights.InsightsScoreCardDetail
import dev.healthlog.android.screens.isHealthRecordRoute
import dev.healthlog.android.screens.isMovementRoute
import dev.healthlog.android.screens.isWellbeingRoute
import dev.healthlog.android.screens.labs.LabResultDetailScreen
import dev.healthlog.android.screens.labs.LabsDestinations
import dev.healthlog.android.screens.labs.isLabsRoute
import dev.healthlog.android.screens.measure.MeasureSheetState
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.screens.measurements.MeasurementsDestinations
import dev.healthlog.android.screens.measurements.isMeasurementsRoute
import dev.healthlog.android.screens.medications.IntakeSiteCaptureSheet
import dev.healthlog.android.screens.medications.MedicationIntakeForm
import dev.healthlog.android.screens.medications.MedicationQuickIntakeSheet
import dev.healthlog.android.screens.medications.MedicationsDestinations
import dev.healthlog.android.screens.medications.MedicationsScreen
import dev.healthlog.android.screens.medications.QuickMarkQueuedBanner
import dev.healthlog.android.screens.mood.MoodScreen
import dev.healthlog.android.screens.notifications.ReminderAccessNotice
import dev.healthlog.android.screens.onboarding.SetupCardHost
import dev.healthlog.android.screens.onboarding.SetupCardReads
import dev.healthlog.android.screens.onboarding.SetupTaskRoute
import dev.healthlog.android.screens.personalsettings.EditProfileSheet
import dev.healthlog.android.screens.search.RecordSearchScreen
import dev.healthlog.android.screens.settings.HlMoreDestinations
import dev.healthlog.android.screens.settings.MoreScreen
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.screens.settings.sub.AppleHealthIntegrationDetailScreen
import dev.healthlog.android.screens.settings.sub.ServerAccessHeadersScreen
import dev.healthlog.android.screens.settings.sub.SettingsInjectionSitesScreen
import dev.healthlog.android.screens.settings.sub.SettingsInsightsCustomizationScreen
import dev.healthlog.android.screens.settings.sub.ShareWithClinicianScreen
import dev.healthlog.android.screens.sharing.UnifiedSharingScreen
import dev.healthlog.android.screens.timeline.TimelineGap
import dev.healthlog.android.screens.timeline.TimelineScreen
import dev.healthlog.android.screens.timeline.TimelineServices
import dev.healthlog.android.screens.visits.PractitionerPickerRow
import dev.healthlog.android.screens.visits.VisitDetailScreen
import dev.healthlog.android.screens.visits.VisitSheet
import dev.healthlog.android.screens.visits.VisitSheetTarget
import dev.healthlog.android.screens.visits.VisitsDestinations
import dev.healthlog.android.screens.visits.isVisitsRoute
import dev.healthlog.android.services.HealthSyncProgress
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.AppRouter.TabIdentifier
import dev.healthlog.android.stores.InsightsRoute
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.SharingRoute
import dev.healthlog.android.stores.ShellQuickRequest
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.stores.consumeAskCoachRequest
import dev.healthlog.android.stores.consumeShellRequests
import dev.healthlog.android.stores.dismissHealthConnectBanner
import dev.healthlog.android.stores.foregroundDashboardSummary
import dev.healthlog.android.stores.hasDeclinedHealthData
import dev.healthlog.android.stores.injectionSitePrefsStore
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.stores.openAboutMe
import dev.healthlog.android.stores.openDocuments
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
    var showMedicationQuickIntakeSheet by mutableStateOf(false)

    /** The form of a reading, and the metric it opens with. */
    var showMeasureSheet by mutableStateOf(false)
        private set
    private var measureKind: MetricKind? = null
    var showMoodQuickEntrySheet by mutableStateOf(false)
    var showCycleCaptureSheet by mutableStateOf(false)

    /** The one sheet of the coach, whatever page asked for it. */
    var coachLaunch: CoachLaunch? by mutableStateOf(null)

    /** A dose from the capture sheet waits for the network. */
    var quickIntakeQueuedAt: Instant? by mutableStateOf(null)
    private var quickIntakeQueuedTask: Job? = null

    /** Null leaves the metric to the form: the one that was logged last. */
    fun openMeasureSheet(kind: MetricKind? = null) {
        measureKind = kind
        showMeasureSheet = true
    }

    fun closeMeasureSheet() {
        showMeasureSheet = false
    }

    fun makeMeasureSheetState() = MeasureSheetState(container, measureKind)

    /** From a page: the form of its metric, or the picker where it has none. */
    val logMeasurement: (MetricKind?) -> Unit = { kind -> if (kind == null) showCapturePicker = true else openMeasureSheet(kind) }

    fun surfaceQuickIntakeQueuedBanner() {
        quickIntakeQueuedAt = HLClock.now()
        quickIntakeQueuedTask?.cancel()
        quickIntakeQueuedTask = Task {
            delay(3.seconds)
            quickIntakeQueuedAt = null
        }
    }

    /** From `AppRouter+SymptomEntry.swift`: the page stands on the stack of the first tab. */
    fun openSymptomQuickEntry() {
        router.selectedTab = TabIdentifier.home
        router.homePath.clear()
        router.homePath += PushedPage { SymptomQuickEntryPage(container, onBack = { router.homePath.pop() }) }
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
    OpensSharedFiles(container)
    val density = LocalDensity.current
    var offlineHeight by remember { mutableIntStateOf(0) }
    HLGlassScope {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.fillMaxSize().hlGlassSource()) {
                    // The pages begin below the strip. iOS 1.8.0 lays it over the back button.
                    CompositionLocalProvider(
                        LocalAskCoach provides { shell.coachLaunch = it },
                        LocalTopNotice provides with(density) { offlineHeight.toDp() },
                    ) { Tabs(shell, container, permissions, tabs, selection) }
                }
                // Over the pages, and what they show is blurred behind it. One below the other: two may have something to say at once.
                Column(Modifier.align(Alignment.TopCenter).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.onSizeChanged { offlineHeight = it.height }) { ReachabilityBanner(container.backendAvailability.isOnline) }
                    QueuedNotice(shell.quickIntakeQueuedAt != null)
                    AlreadyTakenNotice(container.alreadyTakenNotice.current)
                }
            }
            // `.safeAreaInset(edge: .bottom)`: the bar gives way.
            FirstLoginSyncBanner(container.syncStateStore, container.overview.dashboardStore, healthProgress ?: HealthSyncProgress(), container.defaults)
        }
    }
    // The start page reads its summary itself on iOS. Until it is here the shell does, or the note of the first sync has nothing to end on.
    LaunchedEffect(container) {
        if (container.overview.dashboardStore.summary == null) container.foregroundDashboardSummary()
    }
    // A notice counts as read only when somebody could see it.
    LifecycleResumeEffect(container) {
        container.alreadyTakenNotice.isVisible = true
        onPauseOrDispose { container.alreadyTakenNotice.isVisible = false }
    }
    CapturePicker(shell, container)
    CoachHost(shell, container)
    // Not over the picker or a form: whoever is entering something is not asked in the middle of it.
    val isEntering = shell.showCapturePicker || shell.showMeasureSheet || shell.showMedicationQuickIntakeSheet || shell.showMoodQuickEntrySheet || shell.showCycleCaptureSheet || shell.coachLaunch != null
    if (!isEntering) ReminderPermissionFlow(container)
    AIConsentHost(container)
}

/** What another app shared waits in the vault for a yes. Also when it came while nobody was signed in or the app was locked. */
@Composable
private fun OpensSharedFiles(container: AppContainer) {
    val intake = LocalDocumentIntake.current ?: return
    LaunchedEffect(intake.arrivals) { if (intake.takeArrival()) container.appRouter.openDocuments() }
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
        // Without a word on it the plus says what it does.
        Tab(title, tab.systemImage, tab.id, if (tab.isAction) localizedString("Add measurement") else title, tab.isAction)
    },
    selection,
    onSelect = { shell.select(it, displayed = selection) },
) {
    val slots = remember(container) { visitSlots(container) }
    CompositionLocalProvider(LocalScrollsToTop provides shell.scrollsToTop, LocalVisitSlots provides slots) {
        TabPages(TabIdentifier.entries, selection) { tab -> TabContent(tab, container, permissions, shell.logMeasurement) }
    }
    UndoSlot(container.undoCoordinator)
}

/** `.transition(.move(edge: .top).combined(with: .opacity))` */
@Composable
private fun TopNotice(isShown: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(
    isShown,
    enter = slideInVertically(hlAnimation(swiftUISmooth())) { -it } + fadeIn(hlAnimation(swiftUISmooth())),
    exit = slideOutVertically(hlAnimation(swiftUISmooth())) { -it } + fadeOut(hlAnimation(swiftUISmooth())),
) { content() }

/** The page the dose was entered over does not show it: without this nobody learns that it only waits. */
@Composable
private fun QueuedNotice(isShown: Boolean) = TopNotice(isShown) { QuickMarkQueuedBanner() }

/** The words of the quiet notification of iOS, until this app has notifications. */
@Composable
private fun AlreadyTakenNotice(already: MedicationAlreadyTaken?) {
    // What was said stays while it slides away.
    var last by remember { mutableStateOf(already) }
    if (already != null) last = already
    TopNotice(already != null) {
        // Said aloud too, as a notification is.
        val notice = Modifier.testTag("med.alreadyTaken.notice").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
        Column(notice.padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm)) {
            HLCard {
                Text(localizedString("med.already_taken.title"), HLTextRole.rowTitle)
                Text(last?.message.orEmpty(), HLTextRole.rowSubtitle)
            }
        }
    }
}

@Composable
private fun TabContent(tab: TabIdentifier, container: AppContainer, permissions: PhoneOnboardingPermissions, logMeasurement: (MetricKind?) -> Unit) {
    val router = container.appRouter
    val server = container.configuredServer
    when (tab) {
        TabIdentifier.home, TabIdentifier.measure ->
            NavigationStack(
                router.homePath,
                root = {
                    // Another server, or a new version of it: the page is built anew from what it can do.
                    key(ServerFeatureKeys.observed.value) {
                        DashboardScreen(container, dashboardDoors(container, { logMeasurement(null) }), notices = { HomeNotices(container, permissions, onCapture = { logMeasurement(null) }) })
                    }
                },
                destination = { error("no page for $it") },
            )
        TabIdentifier.meds ->
            NavigationStack(router.medsPath, root = { MedicationsScreen(container, notice = { ReminderAccessNotice(container) }) }, destination = { MedicationsDestinations(it, container) })
        TabIdentifier.insights ->
            NavigationStack(
                router.insightsPath,
                root = { InsightsTab(container, healthRecordRoutes(container, router.insightsPath), logMeasurement) },
                destination = {
                    when {
                        it is InsightsPageRoute -> InsightsDestinations(it, container, router.insightsPath, healthRecordRoutes(container, router.insightsPath), logMeasurement)
                        it == SettingsRoute.insightsCustomization -> SettingsInsightsCustomizationScreen(container, LocalDismiss.current)
                        it == InsightsRoute.timeline -> TimelinePage(container, router.insightsPath)
                        isMeasurementsRoute(it) -> MeasurementsDestinations(it, container, router.insightsPath, logMeasurement)
                        isWellbeingRoute(it) -> WellbeingPage(it, container, router.insightsPath)
                        isFiledRecordRoute(it) -> FiledRecordPage(it, container, router.insightsPath)
                        isMovementRoute(it) -> MovementPage(it, container, router.insightsPath, logMeasurement)
                        else -> MedicationsDestinations(it, container, router.insightsPath)
                    }
                },
            )
        TabIdentifier.more -> NavigationStack(router.morePath, root = { MoreScreen(container) }, destination = { MorePage(it, container, permissions, logMeasurement) })
    }
}

/** Where the start page leads. What this app does not have yet opens in the browser. */
@Composable
private fun dashboardDoors(container: AppContainer, onCapture: () -> Unit): DashboardDoors {
    val openURL = LocalUriHandler.current
    val router = container.appRouter
    val server = container.configuredServer
    val openWeb = { href: String -> TodayAsksPresentation.webURL(href, server.baseURL)?.let(openURL::openUri) ?: Unit }
    val openWellbeing = { route: WellbeingRoute ->
        router.selectedTab = TabIdentifier.more
        router.morePath.clear()
        router.morePath += route
    }
    var score: InsightsScoreCardDetail? by remember { mutableStateOf(null) }
    ScoreSheet(score, container) { score = null }
    return DashboardDoors(
        openScore = { score = it },
        openCycle = { openWellbeing(WellbeingRoute.cycle) },
        openCheckups = { visit ->
            if (visit == null) {
                router.openSettings(SettingsRoute.checkups)
            } else {
                router.selectedTab = TabIdentifier.more
                router.morePath.clear()
                router.morePath += MoreRoute.visits
            }
        },
        openMentalWellbeingCheckIn = { openWellbeing(WellbeingRoute.mentalWellbeing) },
        openRhythmEvents = { router.requestInsightsOverview() },
        openWeb = openWeb,
        openAccount = { router.openSettings(SettingsRoute.account) },
        openCustomization = { router.openSettings(SettingsRoute.dashboardCustomization) },
        openHealthSync = { router.openSettings(SettingsRoute.appleHealthDetail) },
        openServerSync = { router.openSettings(SettingsRoute.serverSync) },
        openCapture = onCapture,
        siteCapture = { medication, onConfirm -> IntakeSiteCaptureSheet(container.medicationsStore, container.injectionSitePrefsStore, medication, onConfirm = onConfirm) },
        intakeForm = { dose -> MedicationIntakeForm(container.medicationsStore, preselectedMedicationID = dose.medicationId, cameFor = dose.slotAt, onDone = {}) },
    )
}

@Composable
private fun TimelinePage(container: AppContainer, path: SnapshotStateList<Any>) {
    val router = container.appRouter
    TimelineScreen(
        TimelineServices.of(container),
        openGap = { target ->
            when (target) {
                // The page has the form itself.
                TimelineGap.Target.AddLifeEvent -> Unit
                TimelineGap.Target.Integrations -> router.openSettings(SettingsRoute.integrations)
                is TimelineGap.Target.Section -> {
                    val page = when (target.lane) {
                        TimelineLaneKey.illness -> MoreRoute.illness
                        TimelineLaneKey.seizures -> MoreRoute.seizures
                        TimelineLaneKey.vaccinations -> MoreRoute.vaccinations
                        TimelineLaneKey.labs -> MoreRoute.labs
                        else -> MoreRoute.visits
                    }
                    router.selectedTab = TabIdentifier.more
                    router.morePath.clear()
                    router.morePath += page
                }
            }
        },
        onBack = { path.pop() },
    )
}

/** The pages of the record and of a medication it names stand on the same stack as the settings. */
@Composable
private fun MorePage(route: Any, container: AppContainer, permissions: PhoneOnboardingPermissions, logMeasurement: (MetricKind?) -> Unit) {
    val path = container.appRouter.morePath
    when {
        isHealthRecordRoute(route) -> HealthRecordDestinations(route, container, healthRecordRoutes(container, path), onBack = { path.pop() })
        isMeasurementsRoute(route) -> MeasurementsDestinations(route, container, path, logMeasurement)
        isFiledRecordRoute(route) -> FiledRecordPage(route, container, path)
        route is MedicationDetailRoute -> MedicationsDestinations(route, container, path)
        isWellbeingRoute(route) -> WellbeingPage(route, container, path)
        isMovementRoute(route) -> MovementPage(route, container, path, logMeasurement)
        route is MetricRoute -> MetricPage(route.kind, container, path, healthRecordRoutes(container, path), logMeasurement)
        route == MoreRoute.timeline -> TimelinePage(container, path)
        route is InsightsPageRoute -> InsightsDestinations(route, container, path, healthRecordRoutes(container, path), logMeasurement)
        route == MoreRoute.search -> RecordSearchScreen(container.recordSearchStore, RecordSearchPageView(container, path, healthRecordRoutes(container, path), LocalUriHandler.current)::open, onBack = { path.pop() })
        route == MoreRoute.shareWithDoctor -> UnifiedSharingScreen(container, onBack = { path.pop() })
        route is SharingRoute -> UnifiedSharingScreen(container, route, onBack = { path.pop() })
        route == SettingsRoute.shareLinks -> ShareWithClinicianScreen(container, onBack = { path.pop() })
        route == SettingsRoute.insightsCustomization -> SettingsInsightsCustomizationScreen(container, LocalDismiss.current)
        route == SettingsRoute.serverAccessHeaders -> ServerAccessHeadersScreen(container, LocalDismiss.current)
        route == SettingsRoute.appleHealthDetail -> HealthConnectPage(container, permissions)
        else -> HlMoreDestinations(route, container)
    }
}

/** The page of a metric behind a record. */
private data class MetricRoute(val kind: MetricKind)

@Composable
private fun MovementPage(route: Any, container: AppContainer, path: SnapshotStateList<Any>, logMeasurement: (MetricKind?) -> Unit) =
    MovementDestinations(route, container, path, openMetric = { path += MetricRoute(it) })

private fun isFiledRecordRoute(route: Any): Boolean = isLabsRoute(route) || isImagingRoute(route) || isDocumentsRoute(route) || isVisitsRoute(route)

/** Labs, imaging, documents and visits lead to one another, so whichever stack one of them stands on has the pages of all four. */
@Composable
private fun FiledRecordPage(route: Any, container: AppContainer, path: SnapshotStateList<Any>) {
    val related = healthRecordRoutes(container, path)
    val openRelated = { link: RelatedLink -> related.openRelated(link, container, path) }
    when {
        isLabsRoute(route) -> LabsDestinations(route, container, path, openRelated)
        isImagingRoute(route) -> ImagingDestinations(route, container, path, openRelated)
        isDocumentsRoute(route) -> DocumentsDestinations(route, container, path, openRelated)
        else -> VisitsDestinations(route, container, path, openRelated)
    }
}

/** The forms of visits, for the pages of the other modules. */
private fun visitSlots(container: AppContainer) = VisitSlots(
    practitionerRow = { title, selected, current, onDeleted, choose -> PractitionerPickerRow(container, title, selected, current, onDeleted, choose) },
    visitSheet = { target ->
        VisitSheet(
            container,
            when (target) {
                is VisitSlots.Target.New -> VisitSheetTarget.New(target.seriesId, target.kind)
                is VisitSlots.Target.Edit -> VisitSheetTarget.Edit(target.id)
            },
        )
    },
)

/** Where the record leads: the profile lies in a sheet over it, as on iOS. */
@Composable
private fun healthRecordRoutes(container: AppContainer, path: SnapshotStateList<Any>): HealthRecordRoutes {
    var editsProfile by remember { mutableStateOf(false) }
    Sheet(editsProfile, { editsProfile = false }) { EditProfileSheet(container) }
    return HealthRecordRoutes(
        editProfile = HealthRecordDoor(leavesApp = false) { editsProfile = true },
        injectionSites = HealthRecordDoor(leavesApp = false) { path += PushedPage { SettingsInjectionSitesScreen(container.injectionSitePrefsStore, onBack = { path.pop() }) } },
        labResult = { reading, openRelated, onBack -> LabResultDetailScreen(container.labsStore, reading, openRelated, onBack) },
        document = { document, openRelated, onBack -> DocumentDetailScreen(container, document, openRelated, open = { path += it }, onBack) },
        visit = { id, openRelated, onBack -> VisitDetailScreen(container, id, openRelated, onBack) },
        episodeDocuments = { EpisodeDocumentsCard(container, it) { route -> path += route } },
    )
}

@Composable
private fun WellbeingPage(route: Any, container: AppContainer, path: SnapshotStateList<Any>) {
    val openURL = LocalUriHandler.current
    WellbeingDestinations(route, container, open = { path += it }, onFillInBrowser = { openURL.open(WebArea.mentalWellbeing, container.configuredServer) })
}

/** From the integrations. Its questions go to the phone the way the setup puts them. */
@Composable
private fun HealthConnectPage(container: AppContainer, permissions: PhoneOnboardingPermissions) {
    val sync = container.healthSync ?: return
    val connection = permissions.connection
    AppleHealthIntegrationDetailScreen(sync, connection.isRequesting, hasFailed = connection.needsAnAnswer, onConnect = { permissions.reconnectHealth() }, onBack = LocalDismiss.current)
}

/** What stands above the day on the start page: the way to Health Connect for whoever put it off, the setup that is not done, and what keeps the health data from coming. */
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
                SetupTaskRoute.AboutMe -> router.openAboutMe()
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

/** Over the pages and under the sheets, above the bar. */
@Composable
private fun UndoSlot(undo: UndoCoordinator) = HLUndoToastSlot(
    undo.current,
    message = { it.message },
    ttlSeconds = { it.ttl.roundToInt() },
    onUndo = { Task { undo.performUndo() } },
    onDismiss = { undo.dismiss(UndoCoordinator.DismissReason.userDismissed) },
)

/** The coach over whatever page is open, also from a link or a notification. */
@Composable
private fun CoachHost(shell: AuthenticatedShellState, container: AppContainer) {
    val router = shell.router
    LaunchedEffect(router.askCoachRequestCount) {
        if (router.consumeAskCoachRequest()) shell.coachLaunch = CoachLaunch.fromLink(open = shell.coachLaunch)
    }
    val closed = {
        shell.coachLaunch = null
        container.overview.coachConversationStore.pageClosed()
    }
    Sheet(shell.coachLaunch, onDismiss = closed) { launch ->
        AskCoachSheet(container, launch, openAssistantSettings = { router.openSettings(SettingsRoute.assistant) })
    }
}

/** From `AuthenticatedShell+Capture.swift`. */
@Composable
private fun CapturePicker(shell: AuthenticatedShellState, container: AppContainer) {
    val gate = container.moduleGate
    OnChange(shell.showCapturePicker) { wasShown, isShown ->
        if (!wasShown || isShown) return@OnChange
        val action = shell.pendingCaptureAction ?: return@OnChange
        shell.pendingCaptureAction = null
        when (action) {
            CapturePickerSheet.CaptureAction.medication -> shell.showMedicationQuickIntakeSheet = true
            CapturePickerSheet.CaptureAction.mood -> shell.showMoodQuickEntrySheet = true
            CapturePickerSheet.CaptureAction.cycle -> shell.showCycleCaptureSheet = true
            CapturePickerSheet.CaptureAction.symptom -> shell.openSymptomQuickEntry()
            CapturePickerSheet.CaptureAction.measurement -> shell.openMeasureSheet()
        }
    }
    // Picked up when they are made and when the shell comes back: behind the lock it is off the screen and would miss them.
    val router = shell.router
    LaunchedEffect(router.moodQuickEntryRequestCount, router.medicationQuickIntakeRequestCount, router.measurePrefillRequestCount) {
        for (request in router.consumeShellRequests()) {
            when (request) {
                ShellQuickRequest.Mood -> shell.showMoodQuickEntrySheet = true
                ShellQuickRequest.MedicationQuickIntake -> shell.showMedicationQuickIntakeSheet = true
                is ShellQuickRequest.MeasurePrefill -> shell.openMeasureSheet(request.kind)
            }
        }
    }
    Sheet(shell.showCapturePicker, onDismiss = { shell.showCapturePicker = false }) {
        CapturePickerSheet(
            showsCycleRow = container.cycleGate.isCycleTrackingAvailable,
            showsSymptomRow = gate.isEnabled(ModuleKey.illness) && takesSymptoms(KnownServerVersion.observed.value),
            showsMedicationRow = gate.isEnabled(ModuleKey.medications),
            showsMoodRow = gate.isEnabled(ModuleKey.mood),
            onSelect = {
                shell.pendingCaptureAction = it
                shell.showCapturePicker = false
            },
        )
    }
    Sheet(shell.showMeasureSheet, onDismiss = shell::closeMeasureSheet) { MeasureSheetView(remember { shell.makeMeasureSheetState() }) }
    Sheet(shell.showMedicationQuickIntakeSheet, onDismiss = { shell.showMedicationQuickIntakeSheet = false }) {
        MedicationQuickIntakeSheet(
            container.medicationsStore, container.injectionSitePrefsStore,
            onDismiss = { shell.showMedicationQuickIntakeSheet = false }, onQueued = shell::surfaceQuickIntakeQueuedBanner,
        )
    }
    Sheet(shell.showMoodQuickEntrySheet, onDismiss = { shell.showMoodQuickEntrySheet = false }) {
        MoodScreen(container.moodStore, container.moodTagCatalogStore, container.moodTagManagementStore)
    }
    Sheet(shell.showCycleCaptureSheet, onDismiss = { shell.showCycleCaptureSheet = false }) { CycleCaptureSheet(container.cycleStore, container.settingsStore.unitPreferences) }
}

/** From `SymptomEventsRepository.swift`. */
private fun takesSymptoms(serverVersion: String?): Boolean = serverVersion != null && ServerVersionInfo(serverVersion).isAtLeast("1.43.4")
