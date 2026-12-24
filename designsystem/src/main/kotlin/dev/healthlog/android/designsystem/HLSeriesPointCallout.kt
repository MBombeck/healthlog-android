package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.unitLabel
import java.time.Instant

object HLSeriesPointCallout {
    /** A mean of a day says so. A value of a whole day names no time, also the sum of one. */
    fun title(point: SeriesPoint): String = when {
        isMean(point) -> "Ø ${day(point.at)}"
        point.dayKey != null -> day(point.at)
        else -> title(point.at)
    }

    private fun day(at: Instant): String = "${HLDateFormat.weekday(at, abbreviated = true)}, ${HLDateFormat.dayMonth(at)}"

    fun isMean(point: SeriesPoint): Boolean = listOf("agg-d", "agg-w", "day:").any { point.id.startsWith(it) }

    fun title(date: Instant): String = "${HLDateFormat.weekday(date, abbreviated = true)}, ${HLDateFormat.dayMonth(date)}, ${HLDateFormat.time(date)}"

    fun value(of: SeriesPoint, kind: MetricKind, units: UnitPreferences): String {
        val secondary = of.secondary
        if (secondary != null) return MetricValueFormatter.formatBloodPressure(systolic = of.value, diastolic = secondary, units = units)
        return MetricValueFormatter.formatScalar(of.value, kind = kind, units = units, glucose = MetricValueFormatter.GlucoseSourceState.seriesPreConvertedGlucose)
    }
}

/** The callout of a series: when, and what was measured. [units] come from the account; iOS reads them from the environment. */
@Composable
fun HLSeriesPointCallout(
    point: SeriesPoint,
    kind: MetricKind,
    units: UnitPreferences,
    modifier: Modifier = Modifier,
    isPersonalRecord: Boolean = false,
    displayUnit: String? = null,
) = HLScrubCallout(
    title = HLSeriesPointCallout.title(point),
    value = HLSeriesPointCallout.value(point, kind, units),
    modifier = modifier,
    unit = displayUnit ?: units.unitLabel(kind),
    marksRecord = isPersonalRecord,
)
