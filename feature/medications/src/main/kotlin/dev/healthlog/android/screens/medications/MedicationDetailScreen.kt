package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.designsystem.scrollAnchor
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.Glp1DetailsDTO
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.screens.shared.RelatedRecordsLoadedSection
import dev.healthlog.android.screens.shared.RelatedRecordsModel
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MedicationDetailStore
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.complianceKPIState
import dev.healthlog.android.stores.settledDoses
import dev.healthlog.android.stores.settlingNextDose
import dev.healthlog.android.stores.verlaufGlyphs
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import java.time.Instant

/** The `@State` and the stores of the page. Its actions are the extensions in the files beside this one. */
class MedicationDetailScreenState(medication: Medication, internal val container: AppContainer) {
    val store = MedicationDetailStore(
        medication = medication,
        repo = container.medicationsRepo,
        therapyRepo = container.medicationTherapyLogRepo,
        profileTimeZoneProvider = { container.medicationsStore.profileTimeZone },
    )
    internal val medicationsStore: MedicationsStore get() = container.medicationsStore
    internal val related = RelatedRecordsModel()
    internal var showEndConfirm by mutableStateOf(false)

    /** The form for a dose hours ahead, which no tap books by itself. */
    internal var asksFor: MedicationCardActions.DeviatingDose? by mutableStateOf(null)
    internal var lifecycleError: HLError? by mutableStateOf(null)
    internal var isRunningLifecycle by mutableStateOf(false)
    internal var queuedBannerShownAt: Instant? by mutableStateOf(null)

    /** Of the errors of the list only what came while this page was open and is not read yet belongs here. */
    private var readError: HLError? by mutableStateOf<HLError?>(container.medicationsStore.error, referentialEqualityPolicy())

    /**
     * Why a dose, a correction or an undo was refused. iOS shows this page only
     * its own errors, and a refused mark there jumps back without a word. That
     * something waits for the connection says the other banner.
     */
    internal val refusal: HLError?
        get() = medicationsStore.error?.takeIf { it !== readError && !it.shouldPersistToOutbox }

    /** The next tap, or the person's own reload: what stands there has been read. */
    internal fun dismissRefusal() {
        readError = medicationsStore.error
    }
}

/**
 * The page of one medication: what it is and its plan, the doses of today with
 * their buttons, when it reminds, the adherence with its history, the entries,
 * the supply, the treatments and what is related.
 *
 * Nothing here advises: no effect is judged, no dose is suggested.
 */
@Composable
fun MedicationDetailScreen(
    container: AppContainer,
    medication: Medication,
    /** Where a link opens the page: at its history, at the top with the history unfolded, or as it is. */
    focus: MedicationDetailRoute.Focus = MedicationDetailRoute.Focus.overview,
    onBack: () -> Unit,
) {
    val state = rememberPageStore("detail") { MedicationDetailScreenState(medication, container) }
    val store = state.store
    var isComplianceHistoryExpanded by rememberSaveable { mutableStateOf(focus != MedicationDetailRoute.Focus.overview) }
    var didApplyFocus by rememberSaveable { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val scroll = remember(scrollState) { ScrollViewProxy(scrollState) }
    val retry: () -> Unit = {
        state.dismissRefusal()
        Task { store.load() }
    }

    LaunchedEffect(Unit) { store.load() }
    LaunchedEffect(store.medication.id) { state.loadRelated() }
    // A dose that waited was refused: the page still shows it as done.
    OnChange(state.medicationsStore.refusedFromQueue) { _, _ -> Task { state.reloadHistory() } }
    // omitted: loadGLP1Journals, GLP1DetailStack, InjectionSitePicker, MDRGatedDrugLevelSection: the journals, the body map and the drug level of a GLP-1 medication have their own package
    // inlined: reconcileLowSupplyAlert: the reminders do it with every change of the list

    HLNavigationPage(onBack, title = store.medication.name, actions = state.lifecycleMenu()) {
        val bannerError = state.lifecycleError ?: state.refusal ?: store.error
        HlErrorBannerOverlay(bannerError, retry = retry) {
            // The delete in the menu of an entry asks here.
            HlDeleteConfirmation {
                HlPullToRefresh({
                    state.dismissRefusal()
                    store.load()
                    state.related.reload()
                }) {
                    HLPage(scrollState = scrollState) {
                        Sections(
                            state,
                            isComplianceHistoryExpanded,
                            onToggleHistory = { isComplianceHistoryExpanded = !isComplianceHistoryExpanded },
                            verlaufAnchor = Modifier.scrollAnchor(scroll, "verlauf"),
                        )
                    }
                }
            }
        }
        QueuedBannerOverlay(isShown = state.queuedBannerShownAt != null)
        DeepLinkFocus(focus, didApplyFocus, scroll) { didApplyFocus = true }
    }

    Sheet(state.asksFor, { state.asksFor = null }) { target ->
        MedicationIntakeForm(
            state.medicationsStore, preselectedMedicationID = target.medicationID, startsWithSkip = target.isSkip, cameFor = target.slot, onDone = { Task { state.reloadHistory() } },
        )
    }
    val question = MedicationEndQuestion(store.medication)
    HlConfirmDestructive(
        question.title,
        isPresented = state.showEndConfirm,
        onDismiss = { state.showEndConfirm = false },
        confirm = question.confirm,
        message = question.message,
        cancel = question.cancel,
        action = { state.runLifecycle(MedicationLifecycleAction.end) },
    )
}

/** In the order of every page with a value: the thing itself, how it goes, the history, then supply, notes and links. */
@Composable
private fun Sections(state: MedicationDetailScreenState, isHistoryExpanded: Boolean, onToggleHistory: () -> Unit, verlaufAnchor: Modifier) {
    val store = state.store
    // The stack this page stands in: the one of the medications, or the one of the metric whose chart led here.
    val path = LocalNavigationPath.current
    val display = store.compliance?.complianceDisplay
    val medications = state.medicationsStore
    // A dose that waits for the network stands in the store and not yet in the history of this page.
    val settled = remember(medications.todayIntakes, medications.doseConfirmation) { medications.settledDoses() }
    MedicationHeroSection(
        medications.settlingNextDose(listOf(store.medication), settled).single(),
        profileTimeZone = medications.profileTimeZone,
        latestHistoryTake = MedicationHeroSection.latestTake(store.doseHistory?.rows, store.intakes),
        settledDoses = settled,
        currentDose = display?.currentDose,
        // omitted: onSetUpSchedule, setUpSchedule: the way to the plan comes with the editor
    )
    MedicationDetailDoseActions(store.medication, state.medicationsStore, display, onTap = state::dismissRefusal, onAsk = { status, slot ->
        state.asksFor = MedicationCardActions.DeviatingDose(store.medication.id, HLClock.now(), isSkip = status == IntakeStatus.skipped, slot = slot)
    })
    MedicationReminderSettingsSection(store.medication, display?.currentDose, state.medicationsStore.profileTimeZone)
    ComplianceKPISection(store.complianceKPIState(), verlaufAnchor, isHistoryExpanded, onToggleHistory)
    // Reached by a tap on the number, so it does not show before.
    UnfoldingHistory(isHistoryExpanded) { VerlaufGlyphTrack(store.verlaufGlyphs(days = 90), store.medication.schedule.isWeeklyCadence) }
    // omitted: MedicationEfficacySection: the effect of a medication has its own package

    val ledger = store.doseHistory
    // Nothing logged and nothing due yet is no card.
    if (store.intakes.isNotEmpty() || !ledger?.rows.isNullOrEmpty()) {
        if (ledger != null) {
            LedgerHistorySection(
                rows = { store.doseHistory?.rows.orEmpty() },
                siteFor = { id -> store.intakes.firstOrNull { it.id == id }?.injectionSite },
                actions = LedgerActions(
                    onMarkTaken = { state.ledgerRetroMark(it, IntakeStatus.taken) },
                    onMarkSkipped = { state.ledgerRetroMark(it, IntakeStatus.skipped) },
                    onDelete = { row -> state.deleteCandidate(row)?.let(state::deleteIntake) },
                    onPin = state::ledgerPin,
                    onUnpin = state::ledgerUnpin,
                ),
                scheduledDose = store.medication.dose,
            )
        } else {
            IntakeHistorySection(
                IntakeHistorySource(
                    intakes = { store.intakes },
                    hasMore = { store.hasMoreIntakes },
                    totalCount = { store.intakesMeta?.total },
                    isLoading = { store.isLoading },
                    onLoadMore = { Task { store.loadMoreIntakes() } },
                    onMarkTaken = { state.retroMark(it, IntakeStatus.taken) },
                    onMarkSkipped = { state.retroMark(it, IntakeStatus.skipped) },
                    onDelete = state::deleteIntake,
                    onEditTime = state::editIntakeTime,
                ),
                dose = store.medication.dose,
            )
        }
    }
    store.inventoryItems?.let { items ->
        MedicationInventorySection(
            store.medication,
            items,
            store.inventorySummary,
            // The person's own threshold is mirrored with the alert that uses it. Without it only a server that sends its trigger shows the days.
            runwayDays = MedicationInventorySection.runwayWithinThreshold(
                store.medication.runwayDays,
                threshold = MedicationLowStockTrigger.triggerDays(store.medication, floor = null, accountLeadDays = null),
            ),
        )
    }
    store.details?.inventory?.let { InventorySection(it) }
    doseChangeNote(store.details)?.let { NotesSection(it) }
    // omitted: changeDose: "Change dose" comes with the editor it opens
    MedicationCoursesSection(store.medication, state.container)
    // omitted: MedicationCompositionSection: what a supplement contains is edited and shown in its own package
    RelatedRecordsLoadedSection(state.related) { link ->
        // Of the kinds with a page only the medication is here.
        if (link.kind == RelatedLink.Kind.medication) {
            { path?.add(MedicationDetailRoute(link.recordID)) }
        } else {
            null
        }
    }
    HLSyncStatusFooter(screenLoading = store.isLoading)
}

/** `.transition(.opacity.combined(with: .move(edge: .top)))` under `withAnimation(.smooth(duration: 0.25))`, and the rest of the page makes room. */
@Composable
private fun UnfoldingHistory(isShown: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(
    isShown,
    enter = fadeIn(hlAnimation(swiftUISmooth(0.25))) + slideInVertically(hlAnimation(swiftUISmooth(0.25))) { -it } + expandVertically(hlAnimation(swiftUISmooth(0.25))),
    exit = fadeOut(hlAnimation(swiftUISmooth(0.25))) + slideOutVertically(hlAnimation(swiftUISmooth(0.25))) { -it } + shrinkVertically(hlAnimation(swiftUISmooth(0.25))),
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLPage.spacing)) { content() }
}

/** "Saved, waiting to sync" at the top of the page, over what is there. */
@Composable
private fun QueuedBannerOverlay(isShown: Boolean) = Box(Modifier.fillMaxWidth().padding(top = LocalSafeAreaInsets.current.calculateTopPadding() + HLSpace.sm)) {
    AnimatedVisibility(
        isShown,
        enter = fadeIn(hlAnimation(swiftUISmooth())) + slideInVertically(hlAnimation(swiftUISmooth())) { -it },
        exit = fadeOut(hlAnimation(swiftUISmooth())) + slideOutVertically(hlAnimation(swiftUISmooth())) { -it },
    ) { QuickMarkQueuedBanner() }
}

/** A reminder's link goes to the history, once; coming back from a page above does not scroll again. */
@Composable
private fun DeepLinkFocus(focus: MedicationDetailRoute.Focus, didApply: Boolean, scroll: ScrollViewProxy, onApply: () -> Unit) {
    val topInset = with(LocalDensity.current) { LocalSafeAreaInsets.current.calculateTopPadding().toPx() }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    LaunchedEffect(Unit) {
        if (focus != MedicationDetailRoute.Focus.history || didApply) return@LaunchedEffect
        onApply()
        scroll.scrollTo("verlauf", ScrollViewProxy.Anchor.top, topInset, if (reduceMotion) snap() else tween(250, easing = EaseInOut))
    }
}

/** The note of the last change of the dose that has one. */
private fun doseChangeNote(details: Glp1DetailsDTO?): String? = details?.doseChanges?.asReversed()?.firstNotNullOfOrNull { it.note?.ifEmpty { null } }

// omitted: EditMedicationSheet, MedicationSupplyEditorSheet: opened in the browser until their packages come
// omitted: SupplyEditorTarget, editing: the editors of the supply and of the medication have their own packages
// omitted: composition: what a supplement contains, with its own package
// omitted: sheet: the two sheets of the page are those editors
// omitted: ErrorBanner: HlErrorBannerOverlay draws it and keeps its room free
// inlined: hlRefresh: HlPullToRefresh around the page
