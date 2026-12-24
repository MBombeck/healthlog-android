package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/**
 * What was eaten against what was spent, day by day. Every figure is the
 * server's. Null is "no data" and never zero: a day that lacks one of them has
 * no balance. Today still runs and counts for no mean.
 */
@Serializable(with = EnergyBalanceDTO.Serializer::class)
data class EnergyBalanceDTO(
    val windowDays: Int,
    val days: List<Day>,
    val summary: Summary,
    /** What the profile lacks for an estimate of the energy at rest. */
    val estimateGaps: List<String> = emptyList(),
) {
    @Serializable(with = Day.Serializer::class)
    data class Day(
        val day: String,
        val intakeKcal: Double?,
        val restingKcal: Double?,
        /** Worked out from the profile. */
        val restingEstimated: Boolean = false,
        val activeKcal: Double?,
        val expenditureKcal: Double?,
        val balanceKcal: Double?,
        val trendKcal: Double? = null,
        val partial: Boolean = false,
    ) {
        val id: String
            get() = day

        internal object Serializer : HandWrittenCodable<Day>("EnergyBalanceDTO.Day") {
            override fun init(c: KeyedDecodingContainer) = Day(
                day = c.decode<String>("day"),
                intakeKcal = number(c, "intakeKcal"),
                restingKcal = number(c, "restingKcal"),
                restingEstimated = tryOrNull { c.decodeIfPresent<Boolean>("restingEstimated") } ?: false,
                activeKcal = number(c, "activeKcal"),
                expenditureKcal = number(c, "expenditureKcal"),
                balanceKcal = number(c, "balanceKcal"),
                trendKcal = number(c, "trendKcal"),
                partial = tryOrNull { c.decodeIfPresent<Boolean>("partial") } ?: false,
            )
        }
    }

    @Serializable(with = Summary.Serializer::class)
    data class Summary(val daysWithBalance: Int, val meanIntakeKcal: Double?, val meanExpenditureKcal: Double?, val meanBalanceKcal: Double?) {
        internal object Serializer : HandWrittenCodable<Summary>("EnergyBalanceDTO.Summary") {
            override fun init(c: KeyedDecodingContainer) = Summary(
                daysWithBalance = tryOrNull { c.decodeIfPresent<Int>("daysWithBalance") } ?: 0,
                meanIntakeKcal = number(c, "meanIntakeKcal"),
                meanExpenditureKcal = number(c, "meanExpenditureKcal"),
                meanBalanceKcal = number(c, "meanBalanceKcal"),
            )
        }
    }

    internal object Serializer : HandWrittenCodable<EnergyBalanceDTO>("EnergyBalanceDTO") {
        override fun init(c: KeyedDecodingContainer) = EnergyBalanceDTO(
            windowDays = tryOrNull { c.decodeIfPresent<Int>("windowDays") } ?: 0,
            days = tryOrNull { c.decodeLossyArray<Day>("days") }.orEmpty(),
            summary = tryOrNull { c.decodeIfPresent<Summary>("summary") }
                ?: Summary(daysWithBalance = 0, meanIntakeKcal = null, meanExpenditureKcal = null, meanBalanceKcal = null),
            estimateGaps = tryOrNull { c.decodeIfPresent<List<String>>("estimateGaps") }.orEmpty(),
        )
    }

    // MARK: - What the page shows

    /** The oldest first, without today. */
    val completeDays: List<Day>
        get() = days.filter { !it.partial }

    val runningDay: Day?
        get() = days.lastOrNull { it.partial }

    /** The newest trend, else the mean of the window. */
    val headlineKcal: Double?
        get() = latestTrendKcal ?: summary.meanBalanceKcal

    val latestTrendKcal: Double?
        get() = completeDays.lastOrNull { it.trendKcal != null }?.trendKcal

    val headlineIsTrend: Boolean
        get() = latestTrendKcal != null

    /** Before that there is nothing to weigh up, and no card. */
    val hasIntake: Boolean
        get() = days.any { it.intakeKcal != null }

    /** The newest first. */
    fun listedDays(limit: Int = 7): List<Day> = completeDays.filter { it.balanceKcal != null }.takeLast(limit).reversed()

    val estimatedDayCount: Int
        get() = completeDays.count { it.restingEstimated && it.balanceKcal != null }

    enum class MissingReason { needsProfile, needsExpenditure }

    /** Why there is no figure. */
    val missingReason: MissingReason?
        get() = when {
            headlineKcal != null -> null
            estimateGaps.isEmpty() -> MissingReason.needsExpenditure
            else -> MissingReason.needsProfile
        }
}

private fun number(c: KeyedDecodingContainer, key: String): Double? = tryOrNull { c.decodeIfPresent<Double>(key) }?.takeIf { it.isFinite() }

// omitted: Lossy: `decodeLossyArray` skips what it cannot read
