package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/**
 * Which tiles without a reading leave the start page.
 *
 * A tile the server sent stays while its readings are on their way, and goes a
 * moment after all of them are in and there was nothing. A placeholder stands
 * for a kind the server did not send: it shows only once it has something, and
 * no clock is involved, so it can never flash up.
 */
object DashboardEmptyTilePolicy {
    /** Seconds after the last answer until an empty tile goes. */
    const val loadingTimeoutSeconds = 1.6

    /** Without the moment of the last answer nothing is hidden. */
    fun shouldAutoHide(metric: DashboardMetric, states: Map<MetricKind, MetricDataState>): Boolean =
        shouldAutoHide(metric, states, fanOutSettledAt = null, now = HLClock.now())

    fun shouldAutoHide(
        metric: DashboardMetric,
        states: Map<MetricKind, MetricDataState>,
        fanOutSettledAt: Instant?,
        now: Instant = HLClock.now(),
    ): Boolean {
        if (isSynthPlaceholder(metric)) return shouldAutoHideSynth(metric, states)
        return shouldAutoHideServerEmitted(metric, states, fanOutSettledAt, now)
    }

    /** By what it has, never by the time. */
    private fun shouldAutoHideSynth(metric: DashboardMetric, states: Map<MetricKind, MetricDataState>): Boolean =
        states[metric.kind] !is MetricDataState.Ready && metric.latestValue == null && metric.sparkline.size < 2

    private fun shouldAutoHideServerEmitted(
        metric: DashboardMetric,
        states: Map<MetricKind, MetricDataState>,
        fanOutSettledAt: Instant?,
        now: Instant,
    ): Boolean {
        // There is data outside of the window or behind the filter, or the answer is on its way: the tile says which.
        val state = states[metric.kind] as? MetricDataState.Empty ?: return false
        if (state.reason !is EmptyReason.NoData) return false
        if (metric.latestValue != null || metric.sparkline.size >= 2) return false
        val settled = fanOutSettledAt ?: return false
        return now.timeIntervalSince(settled) >= loadingTimeoutSeconds
    }

    /** The mark `DashboardStore.placeholder` writes. A tile of the server never has it. */
    internal fun isSynthPlaceholder(metric: DashboardMetric): Boolean = metric.id.startsWith("synth-")
}
