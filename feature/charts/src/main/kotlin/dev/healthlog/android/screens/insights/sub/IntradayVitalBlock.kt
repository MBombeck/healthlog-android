package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.dashboard.displayName
import dev.healthlog.android.stores.IntradayVitalStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.Task
import java.time.ZoneId

/** The curve of one day on the pages of the blood oxygen and of the variability. The page makes and reads the store. */
@Composable
fun IntradayVitalBlock(kind: IntradayVitalDTO.Kind, store: IntradayVitalStore?, zone: ZoneId, units: UnitPreferences) {
    val identifier = "insights.metric.${kind.rawValue}.intraday"
    if (store?.hidesCard == true) return
    if (store == null || !store.hasSettledOnce && store.day == null) {
        IntradayLoading("$identifier.loading")
        return
    }
    HLCard(localizedString("insights.intraday.title"), Modifier.testTag(identifier)) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            IntradayNavigator(
                IntradayPulseBlock.dayLabel(store.isOnToday(zone), store.visibleDateKey(zone)), canGoNext = !store.isOnToday(zone), identifier,
                previous = { Task { store.goToPreviousDay(zone) } },
                next = { Task { store.goToNextDay(zone) } },
            )
            val day = store.dayOnScreen(zone)?.takeIf { it.hasCurve }
            if (day != null) {
                // Which statistic the server picked for the variability of the day.
                IntradayVitalBlock.statisticKey(day.hrvStatistic)?.let { Text(localizedString(it), HLTextRole.rowSubtitle, Modifier.testTag("$identifier.statistic")) }
                IntradayCaption(day.chartDay, "$identifier.coverage")
            }
            when {
                day != null -> IntradayPulseChartView(day.chartDay, units, kind.metric, IntradayVitalBlock.statisticKey(day.hrvStatistic)?.let { localizedString(it) } ?: kind.metric.displayName)
                store.isLoading -> HLBlockLoading(HLChartStyle.heightRegular)
                store.loadFailed -> HLBlockFailure(message = localizedString("insights.intraday.loadFailed"), retryIdentifier = "$identifier.retry") { store.load(zone) }
                else -> HLEmptyNote(localizedString(IntradayVitalBlock.emptyKey(kind)), Modifier.testTag("$identifier.empty"))
            }
        }
    }
}

object IntradayVitalBlock {
    /** The pages of the blood oxygen and of the variability, on a server that lists the feature. */
    fun kind(`for`: MetricKind, featureKeys: String?): IntradayVitalDTO.Kind? =
        if (ServerFeatureKeys.isOpen(ServerFeatureKey.vitalIntraday, stored = featureKeys)) IntradayVitalDTO.Kind.entries.firstOrNull { it.metric == `for` } else null

    fun statisticKey(statistic: IntradayVitalDTO.HRVStatistic?): String? = when (statistic) {
        IntradayVitalDTO.HRVStatistic.sdnn -> "insights.intraday.series.hrvSdnn"
        IntradayVitalDTO.HRVStatistic.rmssd -> "insights.intraday.series.hrvRmssd"
        null -> null
    }

    fun emptyKey(kind: IntradayVitalDTO.Kind): String = when (kind) {
        IntradayVitalDTO.Kind.spo2 -> "insights.intraday.vital.empty.spo2"
        IntradayVitalDTO.Kind.hrv -> "insights.intraday.vital.empty.hrv"
    }
}
// inlined: identifier, card, navigator, caption, content, seriesName, dayLabel, zone: IntradayVitalBlock above
