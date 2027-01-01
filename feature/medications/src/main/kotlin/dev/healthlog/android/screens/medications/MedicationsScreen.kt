package dev.healthlog.android.screens.medications

import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.healthlog.android.cache.RefreshIntent
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationDetailRoute
import dev.healthlog.android.stores.MedicationReminderLanding
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.archive
import dev.healthlog.android.stores.archivedMedications
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.hiddenActiveMedications
import dev.healthlog.android.stores.injectionSitePrefsStore
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.refreshDoseStateIfStale
import dev.healthlog.android.stores.settledDoses
import dev.healthlog.android.stores.synthesizedPlaceholderID
import dev.healthlog.android.stores.unarchive
import dev.healthlog.android.stores.visibleActiveMedications
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.Task
import java.time.Instant

/** A page of the stack: the medication as the list had it, and where its page opens. */
private data class MedicationPage(val medication: Medication, val focus: MedicationDetailRoute.Focus)

/**
 * Every page of the medications stack. The shell hands it to the
 * `NavigationStack` that has [MedicationsScreen] at its root, and to the ones
 * whose pages lead to a medication.
 */
@Composable
fun MedicationsDestinations(route: Any, container: AppContainer, path: SnapshotStateList<Any> = container.appRouter.medsPath) {
    val store = container.medicationsStore
    val back = { path.pop() }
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

/**
 * The medications tab: one card each, then the hidden and the archived ones
 * folded. The stack around it and the undo at the foot are the shell's.
 */
@Composable
fun MedicationsScreen(
    container: AppContainer,
    /** What keeps the reminders from coming, above the cards. `CriticalAlarmFailureBanner` stands there on iOS. */
    notice: @Composable () -> Unit = {},
) {
    val store = container.medicationsStore
    val visibility = container.medicationVisibilityStore
    val path = container.appRouter.medsPath
    var isPresentingAdd by rememberSaveable { mutableStateOf(false) }
    var isPresentingCustomize by rememberSaveable { mutableStateOf(false) }
    var editing: Medication? by remember { mutableStateOf(null) }
    var archiveConfirmTarget by remember { mutableStateOf<Medication?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var interstitial by remember { mutableStateOf<MedicationQuickInterstitial?>(null) }
    val askSite: (QuickSiteCapture) -> Unit = { interstitial = MedicationQuickInterstitial.InjectionSite(it) }
    var landing by remember { mutableStateOf<MedicationReminderLanding?>(null) }
    val scrollState = rememberScrollState()
    val scroll = remember(scrollState) { ScrollViewProxy(scrollState) }

    /** A dose hours ahead is not booked by a tap. */
    fun ask(medication: Medication, status: IntakeStatus, slot: Instant?) {
        interstitial = MedicationQuickInterstitial.DeviatingDose(
            MedicationCardActions.DeviatingDose(medication.id, HLClock.now(), isSkip = status == IntakeStatus.skipped, slot = slot),
        )
    }

    LaunchedEffect(Unit) {
        // A dose state older than two minutes shows neutrally until the answer.
        store.refreshDoseStateIfStale()
        // Forced: a dose this device marked must not stand on without the server's word.
        Task { store.load(force = true) }
    }
    OnForeground { Task { store.loadOnForeground() } }
    MedicationLandingConsumer(container.appRouter, store, landing) { landing = it }

    HLNavigationPage(onBack = null) {
        val phase = loadPhase(store)
        // The page says it itself where there is nothing else to show.
        HlErrorBannerOverlay(store.error.takeUnless { phase is HLLoadPhase.Error }, retry = { Task { store.load() } }) {
            // The one refresh a person asks for, so it says so and is forced.
            HlPullToRefresh({ store.load(force = true, intent = RefreshIntent.userInitiated) }) {
                HLPage(scrollState = scrollState) {
                    HLTabHeader(
                        localizedString("Medications"),
                        actions = HLTabHeaderActions(
                            HLTabHeaderAction.settings(localizedString("med.layout.customize.title"), "medications.header.customizeButton") {
                                isPresentingCustomize = true
                            },
                            HLTabHeaderAction.add(localizedString("Add medication"), "medications.header.addButton") { isPresentingAdd = true },
                        ),
                    )
                    HLStateContainer(
                        phase,
                        skeleton = { MedicationsSkeletonContent() },
                        empty = {
                            // The plus in the header is the one way to add, so there is no second one here.
                            HLEmptyState(icon = "pills", title = localizedString("No medications yet"), modifier = Modifier.testTag("medications.empty"))
                        },
                    ) {
                        notice()
                        val hiddenIDs = visibility.hiddenIDs
                        val hidden = store.hiddenActiveMedications(hiding = hiddenIDs)
                        ActiveMedicationsSection(
                            store = store,
                            medications = store.visibleActiveMedications(hiding = hiddenIDs),
                            todayIntakes = store.derivedTodayIntakes,
                            onOpen = { path += MedicationPage(it, MedicationDetailRoute.Focus.overview) },
                            onArchive = { archiveConfirmTarget = it },
                            onEdit = { editing = it },
                            onMark = { intakeId, status, medication -> dispatchQuickMark(store, intakeId, status, medication, askSite) },
                            onMarkAdHoc = { medication, status -> markAdHoc(store, medication, status, askSite, ask = ::ask) },
                            onAsk = ::ask,
                            onHistory = { path += MedicationPage(it, MedicationDetailRoute.Focus.history) },
                            // Opens at the top with the history unfolded, it does not scroll.
                            onComplianceTap = { path += MedicationPage(it, MedicationDetailRoute.Focus.compliance) },
                            onDeviatingDose = { interstitial = MedicationQuickInterstitial.DeviatingDose(it) },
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
                            }, onOpen = { path += MedicationDetailRoute(it.id) })
                        }
                    }
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }

    Sheet(isPresentingAdd, { isPresentingAdd = false }) { AddMedicationSheet({ isPresentingAdd = false }, store) }
    Sheet(editing, { editing = null }) { EditMedicationSheet(container, it, onSaved = { editing = null }) }
    Sheet(isPresentingCustomize, { isPresentingCustomize = false }) { MedicationsLayoutCustomizeSheet(store, visibility) }
    Sheet(interstitial, { interstitial = null }) { target ->
        when (target) {
            is MedicationQuickInterstitial.InjectionSite -> IntakeSiteCaptureSheet(store, container.injectionSitePrefsStore, target.capture.medication) { site ->
                interstitial = null
                Task { store.markIntakeQuickUndoable(target.capture.intakeId, IntakeStatus.taken, injectionSite = site) }
            }
            is MedicationQuickInterstitial.DeviatingDose ->
                MedicationIntakeForm(
                    store, preselectedMedicationID = target.dose.medicationID, presentation = MedicationIntakeForm.Presentation.sheet,
                    startsWithSkip = target.dose.isSkip, cameFor = target.dose.slot, onDone = {},
                )
        }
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
    // Never read is not the same as none.
    val isUnknown = store.medications.isEmpty() && !store.hasLoadedMedications
    val hasNothing = store.medications.isEmpty() && (store.todayIntakes.isEmpty() || isUnknown)
    return when {
        store.isLoading && hasNothing -> HLLoadPhase.Loading
        isUnknown && store.error != null -> HLLoadPhase.Error { store.load() }
        !store.isLoading && hasNothing && store.error == null -> HLLoadPhase.Empty
        else -> HLLoadPhase.Loaded
    }
}

/** What asks before a dose of this page is written, one at a time. */
sealed interface MedicationQuickInterstitial {
    data class InjectionSite(val capture: QuickSiteCapture) : MedicationQuickInterstitial
    data class DeviatingDose(val dose: MedicationCardActions.DeviatingDose) : MedicationQuickInterstitial
}

/** The dose that waits for its site. */
data class QuickSiteCapture(val intakeId: String, val medication: Medication)

/** Every tap on Taken and Skipped of this page. A dose of an injection whose sites are tracked asks for the site first. */
private fun dispatchQuickMark(store: MedicationsStore, intakeId: String, status: IntakeStatus, medication: Medication, askSite: (QuickSiteCapture) -> Unit) {
    if (status == IntakeStatus.taken && medication.injectionSiteCaptureEnabled) return askSite(QuickSiteCapture(intakeId, medication))
    Task { store.markIntakeQuickUndoable(intakeId, status) }
}

/**
 * Without a dose the card could name, the tap books the slot that is due by
 * the plan, at once: a dose that waits for an answer of the server is gone with
 * the app. One that is not due yet is asked about, and so is a planned
 * medication without any: a dose "for now" stands on no slot. Taken as needed it is for now.
 */
private fun markAdHoc(
    store: MedicationsStore,
    medication: Medication,
    status: IntakeStatus,
    askSite: (QuickSiteCapture) -> Unit,
    ask: (Medication, IntakeStatus, Instant?) -> Unit,
) {
    val now = HLClock.now()
    val scheduledFor = ActiveMedicationsSection.resolveAdHocScheduledFor(
        medication,
        now = now,
        timeZone = store.profileTimeZone,
        settled = store.settledDoses(),
    )
    val standsOnNoSlot = scheduledFor == now && IntakeSlotAttribution.hasPlan(medication)
    if (standsOnNoSlot || scheduledFor.timeIntervalSince(now) > DoseTakeRule.dueLead) return ask(medication, status, scheduledFor.takeUnless { standsOnNoSlot })
    dispatchQuickMark(store, MedicationIntake.synthesizedPlaceholderID(medication.id, scheduledFor), status, medication, askSite)
}

// omitted: MedicationsDaySection: the day beside the list on the wide window of the iPad; the phone has one column
// omitted: CriticalAlarmFailureBanner: says that an alarm could not be set; on Android one obstacle stands before every alarm, and `notice` names it
// omitted: PushRelayDegradedLine: there is no relay on Android
// omitted: font hlTitle2 0 of 3: the page without a container, which there always is
