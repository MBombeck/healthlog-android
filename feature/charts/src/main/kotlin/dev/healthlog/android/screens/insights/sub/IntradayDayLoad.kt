package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.IntradayDays
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.timeIntervalSince
import java.time.ZoneId
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Reads the curve of the day for the page: when it appears, in another time
 * zone, and at midnight, when an open page would go on showing yesterday.
 */
@Composable
internal fun IntradayDayLoad(kind: MetricKind, vital: IntradayVitalDTO.Kind?, zone: ZoneId, freshness: LoadFreshness, load: suspend () -> Boolean) {
    if (!IntradayPulseBlock.isAvailable(kind) && vital == null) return
    var today by remember(zone) { mutableStateOf(IntradayDays.dayKey(zone)) }
    LaunchedEffect(zone) {
        while (true) {
            val now = HLClock.now()
            val tomorrow = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
            delay(maxOf(tomorrow.timeIntervalSince(now), 1.0).seconds)
            today = IntradayDays.dayKey(zone)
        }
    }
    HlFreshTask(listOf(kind, zone.id, today, vital), freshness) { load() }
}
// inlined: vitalStore, loadIntradayDay, Key, dayTurns: InsightsMetricScreenState and the composable above
