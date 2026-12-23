package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.cache.RefreshIntent
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MedicationReminderLanding
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.adHocDaySlots
import dev.healthlog.android.stores.archive
import dev.healthlog.android.stores.archivedMedications
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.hiddenActiveMedications
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.refreshDoseStateIfStale
import dev.healthlog.android.stores.synthesizedPlaceholderID
import dev.healthlog.android.stores.unarchive
import dev.healthlog.android.stores.visibleActiveMedications
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.rounded


/** A page of the stack: the medication as the list had it, and where its page opens. */
private data class MedicationPage(val medication: Medication, val focus: MedicationDetailRoute.Focus)

/**
 * The medications tab: one card each, then the hidden and the archived ones
 * folded, and the pages that open from here.
 *
 * [addMedicationSheet] is the form for a new one. Without it there is no plus.
 */
@Composable
fun MedicationsScreen(container: AppContainer, addMedicationSheet: (@Composable (onSaved: () -> Unit) -> Unit)? = null) = Box {
    NavigationStack(
        container.appRouter.medsPath,
        root = { MedicationsList(container, addMedicationSheet) },
        destination = { route -> MedicationsDestination(container, route) },
    )
    // Swift: the slot of `AuthenticatedShell`, for every tab.
    val undo = container.undoCoordinator
    HLUndoToastSlot(
        undo.current,
        message = { it.message },
        ttlSeconds = { it.ttl.rounded().toInt() },
        onUndo = { Task { undo.performUndo() } },
        onDismiss = { undo.dismiss() },
    )
}

@Composable
private fun MedicationsDestination(container: AppContainer, route: Any) {
    val store = container.medicationsStore
    val back = { container.appRouter.medsPath.pop() }
    when (route) {
        is MedicationPage -> MedicationDetailScreen(container, route.medication, focus = route.focus, onBack = back)
        // From a link: the id has to be found in the list first.
        is MedicationDetailRoute -> {
            var found by remember { mutableStateOf<Medication?>(null) }
            // Once open the page stays, whatever happens to the list behind it.
            if (found == null) found = store.medications.firstOrNull { it.id == route.id }
            val medication = found
            if (medication != null) {
                MedicationDetailScreen(container, medication, focus = route.focus, onBack = back)
            } else {
                HLNavigationPage(onBack = back) { MedicationDeepLinkPlaceholder(store, route.id) }
            }
        }
    }
}

@Composable
private fun MedicationsList(container: AppContainer, addMedicationSheet: (@Composable (onSaved: () -> Unit) -> Unit)?) {
    val store = container.medicationsStore
    val visibility = container.medicationVisibilityStore
    val path = container.appRouter.medsPath
    var isPresentingAdd by rememberSaveable { mutableStateOf(false) }
    var archiveConfirmTarget by remember { mutableStateOf<Medication?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var deviatingDose by remember { mutableStateOf<MedicationCardActions.DeviatingDose?>(null) }
    var landing by remember { mutableStateOf<MedicationReminderLanding?>(null) }
    val scrollState = rememberScrollState()
    val scroll = remember(scrollState) { ScrollViewProxy(scrollState) }

    LaunchedEffect(Unit) {
        // A dose state older than two minutes shows neutrally until the answer.
        store.refreshDoseStateIfStale()
        // Forced: a dose this device marked must not stand on without the server's word.
        Task { store.load(force = true) }
    }
    OnForeground { Task { store.loadOnForeground() } }
    MedicationLandingConsumer(container.appRouter, store, landing) { landing = it }

    HLNavigationPage(onBack = null) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.load() } }) {
            // The one refresh a person asks for, so it says so and is forced.
            HlPullToRefresh({ store.load(force = true, intent = RefreshIntent.userInitiated) }) {
                HLPage(scrollState = scrollState) {
                    HLTabHeader(
                        localizedString("Medications"),
                        actions = if (addMedicationSheet == null) {
                            HLTabHeaderActions.none
                        } else {
                            HLTabHeaderActions(
                                HLTabHeaderAction.add(localizedString("Add medication"), "medications.header.addButton") { isPresentingAdd = true },
                            )
                        },
                    )
                    HLStateContainer(
                        loadPhase(store),
                        skeleton = { MedicationsSkeletonContent() },
                        empty = {
                            // The plus in the header is the one way to add, so there is no second one here.
                            HLEmptyState(icon = "pills", title = localizedString("No medications yet"), modifier = Modifier.testTag("medications.empty"))
                        },
                    ) {
                        val hiddenIDs = visibility.hiddenIDs
                        val hidden = store.hiddenActiveMedications(hiding = hiddenIDs)
                        ActiveMedicationsSection(
                            store = store,
                            medications = store.visibleActiveMedications(hiding = hiddenIDs),
                            todayIntakes = store.derivedTodayIntakes,
                            onOpen = { path += MedicationPage(it, MedicationDetailRoute.Focus.overview) },
                            onArchive = { archiveConfirmTarget = it },
                            onMark = { intakeId, status, _ -> dispatchQuickMark(store, intakeId, status) },
                            onMarkAdHoc = { medication, status -> markAdHoc(store, medication, status) },
                            onHistory = { path += MedicationPage(it, MedicationDetailRoute.Focus.history) },
                            // Opens at the top with the history unfolded, it does not scroll.
                            onComplianceTap = { path += MedicationPage(it, MedicationDetailRoute.Focus.compliance) },
                            onDeviatingDose = { deviatingDose = it },
                            scroll = scroll,
                            onHide = { visibility.hide(it, undo = container.undoCoordinator) },
                            hiddenCount = hidden.size,
                            landing = landing,
                        )
                        if (hidden.isNotEmpty()) {
                            HiddenMedicationsSection(hidden, showHidden, { showHidden = it }, onUnhide = { visibility.unhide(it.id) })
                        }
                        val archived = store.archivedMedications
                        if (archived.isNotEmpty()) {
                            ArchivedMedicationsSection(archived, showArchived, { showArchived = it }, onUnarchive = { medication ->
                                Task { store.unarchive(medication.id, releasingFrom = visibility) }
                            })
                        }
                    }
                }
            }
        }
    }

    if (addMedicationSheet != null) {
        Sheet(isPresentingAdd, { isPresentingAdd = false }) { addMedicationSheet { isPresentingAdd = false } }
    }
    Sheet(deviatingDose, { deviatingDose = null }) { target ->
        MedicationIntakeForm(store, preselectedMedicationID = target.medicationID, presentation = MedicationIntakeForm.Presentation.sheet, onDone = {})
    }
    HlConfirmDestructive(
        localizedString("Archive medication?"),
        presenting = archiveConfirmTarget,
        onDismiss = { archiveConfirmTarget = null },
        confirm = localizedString("Archive"),
        message = { localizedString("“%@” moves to the archive. History is kept and can be restored later.", it.name) },
        cancel = localizedString("Cancel"),
        action = { target -> Task { store.archive(target.id, releasingFrom = visibility) } },
    )
}

/** `.onChange(of: scenePhase)` for `active`: not when the page opens, only when the app comes back. */
@Composable
private fun OnForeground(action: () -> Unit) {
    val state = remember { Away() }
    LifecycleResumeEffect(Unit) {
        if (state.wasAway) action()
        state.wasAway = false
        onPauseOrDispose { state.wasAway = true }
    }
}

private class Away {
    var wasAway = false
}

/** The outline only for the very first load; later ones keep what is there, and a failure with content shows the banner. */
private fun loadPhase(store: MedicationsStore): HLLoadPhase {
    val hasNothing = store.medications.isEmpty() && store.todayIntakes.isEmpty()
    return when {
        store.isLoading && hasNothing -> HLLoadPhase.Loading
        !store.isLoading && hasNothing && store.error == null -> HLLoadPhase.Empty
        else -> HLLoadPhase.Loaded
    }
}

/**
 * Every tap on Taken and Skipped of this page. iOS asks for the site first when
 * the dose is an injection whose sites are tracked; that sheet is not here yet,
 * and the dose is written as after its "Skip": without a site.
 */
private fun dispatchQuickMark(store: MedicationsStore, intakeId: String, status: IntakeStatus) {
    Task { store.markIntakeQuickUndoable(intakeId, status) }
}

/** Without an open row the tap books today's slot as the server counts it, else now. */
private fun markAdHoc(store: MedicationsStore, medication: Medication, status: IntakeStatus) {
    Task {
        val scheduledFor = ActiveMedicationsSection.resolveAdHocScheduledFor(
            medication,
            now = HLClock.now(),
            timeZone = store.profileTimeZone,
            daySlots = store.adHocDaySlots(medication),
        )
        dispatchQuickMark(store, MedicationIntake.synthesizedPlaceholderID(medication.id, scheduledFor), status)
    }
}

// omitted: MedicationQuickInterstitial, QuickSiteCapture, injectionSite: the choice of the injection site comes with its sheet
