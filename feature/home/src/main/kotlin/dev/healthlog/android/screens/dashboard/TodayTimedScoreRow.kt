package dev.healthlog.android.screens.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.TodayTimeOfDay
import dev.healthlog.android.stores.DailyDigestStore
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.util.HLClock

/**
 * The row in the order of the day. The order is taken when the page is opened
 * and kept until the next opening, a return from a pushed page, another tab or
 * the background.
 */
@Composable
fun TodayTimedScoreRow(
    tiles: List<TodayScoreTile>,
    store: DailyDigestStore,
    layoutStore: DashboardLayoutStore,
    onOpen: (TodayScoreTile) -> Unit,
    modifier: Modifier = Modifier,
    /** [TodayTimeOfDay.isOn]; the picture of the morning shows it regardless. */
    isOn: Boolean = TodayTimeOfDay.isOn,
    isMorning: () -> Boolean = { TodayTimeOfDay.isMorning(at = HLClock.now()) },
) {
    val follows = isOn && TodayTimeOfDay.ringsFollow(
        isRowChoosable = ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardHeroRings),
        chosen = store.morning?.heroRings?.chosenRings,
        layout = layoutStore.layout,
    )
    val lead = { if (follows) TodayTimeOfDay.lead(isMorning = isMorning(), fromToday = tiles.filter { !it.isStale }.map { it.id.ring }.toSet()) else emptyList() }
    var opening by remember { mutableStateOf(TodayTimeOfDay.Opening().drawn(lead())) }
    val currentLead by rememberUpdatedState(lead)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var wasStopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> wasStopped = true
                // With the scores of yesterday nothing is decided: the first read of the new day starts over.
                Lifecycle.Event.ON_START -> if (wasStopped) {
                    wasStopped = false
                    if (store.isReadToday) opening = opening.returned(currentLead())
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    TodayScoreRow(opening.order(tiles, follows = follows, ring = { it.id.ring }), onOpen, modifier)
}
// omitted: onDisappear: a page that left the screen forgets its opening by itself
