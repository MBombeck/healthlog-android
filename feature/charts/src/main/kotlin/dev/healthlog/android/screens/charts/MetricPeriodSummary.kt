package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.suppressesAggregateStats
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale

object MetricPeriodSummary {
    data class Model(
        /** The mean: "122/78", "7 Std. 12 Min." Only spoken, the tiles above show it. */
        val value: String,
        /** Empty for a length of time. */
        val unit: String,
        /** "17. Okt. bis 17. Nov." */
        val period: String,
    ) {
        companion object {
            /** Null when the period has no mean worth naming. */
            fun resolve(store: ChartDetailStore, units: UnitPreferences, now: Instant = HLClock.now()): Model? {
                val stats = store.stats ?: return null
                if (store.kind.suppressesAggregateStats) return null
                val effective = store.effectiveUnits(units)
                val dates = store.chartPoints.map { it.at }
                val domain = MetricChartScale.xDomain(store.range, dates = dates, now = now)
                    ?: dates.takeIf { it.isNotEmpty() }?.let { MetricChartScale.dataDomain(it) }
                    ?: return null
                return Model(
                    value = value(stats.mean, store.diastolicStats?.mean, store.kind, effective),
                    unit = MetricDurationFormat.unit(store.displayUnit(effective), kind = store.kind),
                    period = period(domain, now = now),
                )
            }

            fun value(mean: Double, diastolicMean: Double?, kind: MetricKind, units: UnitPreferences): String {
                MetricDurationFormat.text(mean, kind = kind)?.let { return it }
                if (kind == MetricKind.bloodPressure && diastolicMean != null) {
                    return MetricValueFormatter.formatBloodPressure(systolic = mean, diastolic = diastolicMean, units = units)
                }
                return MetricValueFormatter.formatScalar(mean, kind, units, MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose)
            }

            /** The year only when the period spans two or ends in another one. */
            fun period(domain: ClosedRange<Instant>, calendar: Calendar = Calendar.current, now: Instant = HLClock.now()): String {
                val year = calendar.day(domain.endInclusive).year
                val sameYear = calendar.day(domain.start).year == year && year == calendar.day(now).year
                fun day(date: Instant) = LocaleFormats.current.date(date, if (sameYear) "MMMd" else "yMMMd", Locale.getDefault(), calendar.timeZone)
                return localized("chart.summary.period %@ %@", day(domain.start), day(domain.endInclusive))
            }
        }
    }
}

/** The head of the chart: the period it covers. The mean is only read aloud. */
@Composable
fun MetricPeriodSummary(summary: MetricPeriodSummary.Model, modifier: Modifier = Modifier) {
    val mean = listOf(localizedString("chart.stat.mean"), summary.value, summary.unit).filter { it.isNotEmpty() }.joinToString(" ")
    Text(
        summary.period,
        HLTextRole.note,
        modifier.fillMaxWidth().testTag("chart.card.periodSummary").semantics { contentDescription = "${summary.period}, $mean" },
    )
}
