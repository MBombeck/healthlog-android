package dev.healthlog.android.stores

import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.MetricDataState

/** The state of a tile in a word, for the log. */
internal fun DashboardStore.Companion.stateTag(state: MetricDataState): String = when (state) {
    is MetricDataState.Unknown -> "unknown"
    is MetricDataState.Loading -> "loading"
    is MetricDataState.Ready -> "ready"
    is MetricDataState.Empty -> when (state.reason) {
        is EmptyReason.NoData -> "empty(noData)"
        is EmptyReason.OutsideRange -> "empty(outsideRange)"
        is EmptyReason.SourceFiltered -> "empty(sourceFiltered)"
    }
}
