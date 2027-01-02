package dev.healthlog.android.screens.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekModel
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekStartResult
import dev.healthlog.android.screens.insights.bloodpressureweek.BloodPressureWeekStartSheet
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.isSynthesizedPlaceholder
import dev.healthlog.android.stores.markIntakeQuick
import dev.healthlog.android.stores.openAboutMe
import dev.healthlog.android.stores.tapDose
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The top of the page: what the server asks and the scores, on an older server the hero or its morning read. */
@Composable
fun TodayTopHost(container: AppContainer, doors: DashboardDoors, onShowIntakes: () -> Unit, onDoseRefused: (HLError?) -> Unit = {}) {
    val showsTopCard = container.overview.dashboardLayoutStore.todayCardVisible
    if (TodayHomeD.isOn(featureKeys = ServerFeatureKeys.storedValue())) {
        // The switch of the layout takes the row of scores away; an ask shows whenever something asks.
        TodayAsksHost(container, doors, onShowIntakes)
        if (showsTopCard) TodayScoreRowHost(container, doors)
    } else if (showsTopCard) {
        TodayHeroHost(container, doors, onShowIntakes, onDoseRefused = onDoseRefused)
    }
}

@Composable
fun TodayAsksHost(container: AppContainer, doors: DashboardDoors, onShowIntakes: () -> Unit, modifier: Modifier = Modifier) {
    val store = container.overview.dailyDigestStore
    var ratingAsk by remember { mutableStateOf<DailyAsk?>(null) }
    var weekAsk by remember { mutableStateOf<DailyAsk?>(null) }
    val openPage = { path: String ->
        store.noteAskOpened()
        doors.openWeb(path)
    }
    val asks = store.shownAsks.map { ask -> TodayAskRoute.offered(ask) { snoozable(it, container.medicationsStore) != null } }
    TodayAsksCard(asks, onAction = { ask, action ->
        when (val route = TodayAskRoute.resolve(action, of = ask)) {
            // The sheet is the one way to take a dose here; the digest is read again once the doses of the day change.
            TodayAskRoute.TakeDose -> onShowIntakes()
            is TodayAskRoute.SnoozeDose -> Task { store.settleAsk(itemKey = ask.itemKey) { snooze(route.medicationId, container.medicationsStore) } }
            is TodayAskRoute.Later -> Task { store.askLater(itemKey = ask.itemKey, dismissKey = route.dismissKey) }
            TodayAskRoute.RelayYes, TodayAskRoute.RelayNo, TodayAskRoute.NoticeLater -> openPage(TodayAskRoute.adminPath)
            is TodayAskRoute.Web -> openPage(route.path)
            is TodayAskRoute.Navigate -> {
                store.noteAskOpened()
                TodayHeroActionPerformer(container, doors, onShowIntakes).perform(route.route, railKind = ask.kind)
            }
            TodayAskRoute.EmergencyWallet -> {
                store.noteAskOpened()
                container.appRouter.openAboutMe()
            }
            TodayAskRoute.RateSleep -> ratingAsk = ask
            TodayAskRoute.StartBloodPressureWeek -> weekAsk = ask
            TodayAskRoute.None -> Unit
        }
    }, modifier)
    Sheet(ratingAsk, { ratingAsk = null }) { ask ->
        SleepRatingAskSheet { level ->
            SleepRatingAsk.rate(
                ask, level,
                save = { day, rating -> container.overview.sleepNightRepo.rate(dayKey = day, rating = rating) },
                settled = { Task { store.settleAsk(itemKey = ask.itemKey) { true } } },
            )
        }
    }
    Sheet(weekAsk, { weekAsk = null }) { ask ->
        val model = remember { BloodPressureWeekModel() }
        BloodPressureWeekStartSheet { start, key ->
            model.start(start, idempotencyKey = key, with = container.overview.bloodPressureWeekRepo).also {
                if (it == BloodPressureWeekStartResult.runs) {
                    Task { store.settleAsk(itemKey = ask.itemKey) { true } }
                    // The week stands on the page of the blood pressure.
                    container.appRouter.selectInsightsMetric(MetricKind.bloodPressure)
                }
            }
        }
    }
}

/** The open dose of the medication, when it has a row that can wait. */
private fun snoozable(medicationId: String, store: MedicationsStore): MedicationIntake? =
    store.medications.firstOrNull { it.id == medicationId }?.let { store.tapDose(it, now = HLClock.now()).recorded }?.takeUnless { it.isSynthesizedPlaceholder }

/** The open dose of the medication waits. False when there is none any more. */
private suspend fun snooze(medicationId: String, store: MedicationsStore): Boolean {
    val dose = snoozable(medicationId, store) ?: return false
    return store.markIntakeQuick(intakeId = dose.id, status = IntakeStatus.snoozed).didLand
}

/** The scores of the day, or their outline while the first read is on its way. */
@Composable
fun TodayScoreRowHost(container: AppContainer, doors: DashboardDoors, modifier: Modifier = Modifier) {
    val store = container.overview.dailyDigestStore
    // The health score and the scores of the night come from two reads. The row waits for both, so it stands whole at once.
    when (TodayFirstRead.of(store, isOnline = container.backendAvailability.isOnline)) {
        TodayFirstRead.waits -> TodayScoreRowSkeleton(modifier)
        TodayFirstRead.failed -> TodayHeroHost.RetryCard(modifier, isLoading = store.isLoading && container.backendAvailability.isOnline) { Task { store.refresh() } }
        TodayFirstRead.here -> TodayTimedScoreRow(
            TodayScoreRowPresentation.tiles(digest = store.digest, morning = store.morning, isModuleEnabled = { container.moduleGate.isEnabled(it) }),
            store, container.overview.dashboardLayoutStore,
            onOpen = { TodayScoreDetail.open(it.id, container, doors) },
            modifier = modifier,
        )
    }
}

object TodayHomeDReads {
    /** The asks need the digest whatever the switch of the top card says. */
    fun readsDigest(isOn: Boolean, topCardVisible: Boolean): Boolean = isOn || topCardVisible

    /** Seconds between two looks at the day while the page stays open. The store asks only once the day changed or the read has aged. */
    const val dayWatchSeconds = 60
}

/** Reads the digest for whatever of it is on the page. */
@Composable
fun TodayHomeDReads(container: AppContainer) {
    val store = container.overview.dailyDigestStore
    val isOn = TodayHomeD.isOn(featureKeys = ServerFeatureKeys.storedValue())
    val reads = TodayHomeDReads.readsDigest(isOn = isOn, topCardVisible = container.overview.dashboardLayoutStore.todayCardVisible)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // A new look when the connection comes back. A read that still waits for the one that is gone ends with it.
    LaunchedEffect(reads, lifecycle, container.backendAvailability.isOnline) {
        if (!reads) return@LaunchedEffect
        // Midnight while the page is open: the store looks at the day of the profile itself.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                store.refreshIfStale()
                delay(TodayHomeDReads.dayWatchSeconds.seconds)
            }
        }
    }
    // Back from where an ask led: it may be answered now.
    LifecycleResumeEffect(isOn) {
        if (isOn) Task { store.reloadIfAskWasOpened() }
        onPauseOrDispose {}
    }
    // A dose taken or skipped answers its ask.
    OnChange(DashboardIntakeSignature(container.medicationsStore)) { old, new ->
        if (isOn && DashboardIntakeSignature.shouldRefreshSummary(from = old, to = new)) Task { store.reloadAfterCapabilityChange() }
    }
}
// inlined: perform, rateSleep, startWeek, snooze, open, featureKeys: inside the hosts
// omitted: addEmergencyCardToWallet: Android has no such pass; the emergency information of the person opens
// omitted: isShortWindow: the folded iPhone Duo and the windows of the iPad
// inlined: onOpenVorsorge, sheet 2 of 3, InsightsScoreDetailRoute: openCheckups and openScore of the doors
