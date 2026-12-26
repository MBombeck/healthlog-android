package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.size
import dev.healthlog.android.designsystem.HLStatCell
import dev.healthlog.android.designsystem.HLTimeRange
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.SeriesStats
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the page of a marker works out from the readings that are loaded. The
 * verdict on a reading is the server's and never made here.
 */
object BiomarkerSeries {
    /** The readings of one name, newest first. Without a name there are none. */
    fun rows(forAnalyte: String, `in`: List<LabResultDTO>): List<LabResultDTO> =
        if (forAnalyte.isEmpty()) emptyList() else `in`.filter { it.analyte.equals(forAnalyte, ignoreCase = true) }.sortedByDescending { it.takenAt }

    /** Kotlin cannot tell the two by the name of their parameter alone. */
    fun linkedRows(forBiomarkerId: String, `in`: List<LabResultDTO>): List<LabResultDTO> =
        `in`.filter { it.biomarkerId == forBiomarkerId }.sortedByDescending { it.takenAt }

    /** A reading whose time cannot be read stays: nothing is dropped without a word. */
    fun windowed(rows: List<LabResultDTO>, range: HLTimeRange, now: Instant = HLClock.now()): List<LabResultDTO> {
        if (range == HLTimeRange.all) return rows
        val cutoff = now.atZone(ProfileDay.timeZone).minusDays(range.rawValue.toLong()).toInstant()
        return rows.filter { row -> LabsDateFormat.readingDate(row.takenAt)?.let { it >= cutoff } ?: true }
    }

    /** The usual period when it holds two values to draw, else the next wider one that does, else all of them: no page opens on an empty chart. */
    fun openingRange(`for`: List<LabResultDTO>, now: Instant = HLClock.now()): HLTimeRange =
        HLTimeRange.entries.filter { it.rawValue >= HLTimeRange.standard.rawValue && it != HLTimeRange.all }
            .firstOrNull { valueBearing(windowed(`for`, it, now)).size >= 2 } ?: HLTimeRange.all

    /** Those with a number. "Negative" has no place on an axis and none in a mean. */
    fun valueBearing(rows: List<LabResultDTO>): List<LabResultDTO> = rows.filter { it.value != null }

    fun numericValues(rows: List<LabResultDTO>): List<Double> = rows.mapNotNull { it.value }

    fun stats(`for`: List<LabResultDTO>): SeriesStats? {
        val values = numericValues(`for`)
        if (values.isEmpty()) return null
        val mean = values.sum() / values.size
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        return SeriesStats(mean = mean, min = values.min(), max = values.max(), stdDev = sqrt(variance), count = values.size)
    }

    /** From two numbers on: one would print the same figure in every cell. */
    fun pageStats(`for`: List<LabResultDTO>): SeriesStats? = stats(`for`)?.takeIf { it.count >= 2 }

    fun median(`for`: List<LabResultDTO>): Double? = ChartDetailStore.median(of = numericValues(`for`))

    /**
     * Least and most are readings and keep every digit, with the figure their
     * report printed; mean and median keep three significant digits at least,
     * so a suppressed TSH never reads "0".
     */
    fun statCells(stats: SeriesStats, median: Double?, unit: String, rows: List<LabResultDTO> = emptyList()): List<HLStatCell> {
        fun reading(value: Double) = RecordedNumber.text(value, printed = rows.firstOrNull { it.value == value }?.sourceValue)
        fun statistic(value: Double) = RecordedNumber.statisticText(value, fractionDigits = 1)
        return listOfNotNull(
            HLStatCell(label = localized("Min"), value = reading(stats.min), unit = unit),
            HLStatCell(label = localized("chart.stat.mean"), value = statistic(stats.mean), unit = unit),
            HLStatCell(label = localized("Max"), value = reading(stats.max), unit = unit),
            median?.let { HLStatCell(label = localized("chart.stat.median"), value = statistic(it), unit = unit) },
        )
    }

    /** "10 to 50 U/l", "≥ 4.5". Null without a bound. */
    fun referenceText(low: Double?, high: Double?, unit: String): String? {
        val bare = when {
            low != null && high != null -> HLNumberFormat.range(RecordedNumber.limitText(low), RecordedNumber.limitText(high))
            low != null -> "≥ ${RecordedNumber.limitText(low)}"
            high != null -> "≤ ${RecordedNumber.limitText(high)}"
            else -> return null
        }
        return LabUnit.appending(unit, to = bare)
    }

    data class InRangeShare(val inRange: Int, val judged: Int)

    /** Out of the readings the server judged. Null when it judged none. */
    fun inRangeShare(rows: List<LabResultDTO>): InRangeShare? {
        val judged = rows.filter { it.rangeStatus != LabRangeStatus.unknown }
        return if (judged.isEmpty()) null else InRangeShare(judged.count { it.rangeStatus == LabRangeStatus.inRange }, judged.size)
    }

    /** The points of [BiomarkerChart], with the printed figure of a converted reading. */
    fun chartPoints(rows: List<LabResultDTO>): List<BiomarkerChart.DatedValue> = rows.mapNotNull { row ->
        val date = LabsDateFormat.readingDate(row.takenAt) ?: return@mapNotNull null
        row.value?.let { BiomarkerChart.DatedValue(row.id, date, it, printed = row.sourceValue) }
    }
}

// inlined: LabsRange: HLTimeRange itself
