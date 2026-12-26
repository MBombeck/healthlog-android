package dev.healthlog.android.screens.custommetrics

import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.custommetrics.CustomMetricBandStatus
import dev.healthlog.android.models.custommetrics.CustomMetricDTO
import dev.healthlog.android.models.custommetrics.CustomMetricEntryDTO
import dev.healthlog.android.models.custommetrics.CustomMetricFormat
import dev.healthlog.android.models.custommetrics.bandStatus
import dev.healthlog.android.screens.labs.BiomarkerChart
import dev.healthlog.android.screens.labs.LabsDateFormat
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import kotlin.math.sqrt

/** What the page of an own metric works out from the values that are loaded. */
object CustomMetricSeries {
    /** The decimals the person chose, else the usual ones. */
    fun fractionDigits(decimals: Int?): IntRange = decimals?.coerceIn(0, 6)?.let { it..it } ?: CustomMetricFormat.defaultFractionRange

    /** One decimal at least: the mean of 7 and 8 is 7.5, also where the values are whole. */
    fun statisticFractionDigits(decimals: Int?): IntRange = 0..maxOf(1, fractionDigits(decimals).last)

    /** A value whose time cannot be read stays: nothing a person logged is dropped without a word. */
    fun windowed(entries: List<CustomMetricEntryDTO>, range: HLTimeRange, now: Instant = HLClock.now()): List<CustomMetricEntryDTO> {
        if (range == HLTimeRange.all) return entries
        val cutoff = now.atZone(ProfileDay.timeZone).minusDays(range.days.toLong()).toInstant()
        return entries.filter { entry -> LabsDateFormat.parse(entry.measuredAt)?.let { it >= cutoff } ?: true }
    }

    fun valueBearing(entries: List<CustomMetricEntryDTO>): List<CustomMetricEntryDTO> = entries.filter { it.value != null }

    fun numericValues(entries: List<CustomMetricEntryDTO>): List<Double> = entries.mapNotNull { it.value }

    /** Null without a number. */
    fun stats(`for`: List<CustomMetricEntryDTO>): SeriesStats? {
        val values = numericValues(`for`)
        if (values.isEmpty()) return null
        val mean = values.sum() / values.size
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        return SeriesStats(mean = mean, min = values.min(), max = values.max(), stdDev = sqrt(variance), count = values.size)
    }

    fun median(`for`: List<CustomMetricEntryDTO>): Double? = ChartDetailStore.median(of = numericValues(`for`))

    fun chartPoints(entries: List<CustomMetricEntryDTO>): List<BiomarkerChart.DatedValue> = entries.mapNotNull { entry ->
        val date = LabsDateFormat.parse(entry.measuredAt) ?: return@mapNotNull null
        entry.value?.let { BiomarkerChart.DatedValue(entry.id, date, it) }
    }

    data class InBandCount(val inBand: Int, val total: Int)

    /** Null without a range of the person's own, or without a number. A count, never a grade. */
    fun inBandCount(entries: List<CustomMetricEntryDTO>, metric: CustomMetricDTO): InBandCount? {
        val values = numericValues(entries)
        if (!metric.hasTargetBand || values.isEmpty()) return null
        return InBandCount(values.count { metric.bandStatus(`for` = it) == CustomMetricBandStatus.inBand }, values.size)
    }
}

// inlined: Range: HLTimeRange itself
