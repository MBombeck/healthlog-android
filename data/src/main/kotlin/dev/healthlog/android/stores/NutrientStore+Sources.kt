package dev.healthlog.android.stores

import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDailySeriesDTO
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.NutrientOverviewRowDTO
import dev.healthlog.android.models.NutrientSource
import dev.healthlog.android.models.upperLimitNote

/** What stands beside the total of the newest day: where it came from, and that it was more than is safe, if the server says so. */
data class NutrientLatestBreakdown(val parts: List<NutrientSourcePart>, val upperLimitNote: String?) {
    val isEmpty: Boolean
        get() = parts.isEmpty() && upperLimitNote == null
}

data class NutrientSourcePart(val source: NutrientSource, val amount: Double, val unit: String) {
    val id: String
        get() = source.rawValue
    val amountText: String
        get() = NutrientDisplay.formatted(amount = amount, wireUnit = unit)
}

fun NutrientStore.latestBreakdown(`for`: NutrientCode): NutrientLatestBreakdown = NutrientStore.latestBreakdown(
    series = dailyByCode[`for`],
    row = rows.firstOrNull { it.nutrient == `for` && `for` != NutrientCode.unknown },
)

/** The series comes first. The row stands in for it only when both speak of the same day. */
internal fun NutrientStore.Companion.latestBreakdown(series: NutrientDailySeriesDTO?, row: NutrientOverviewRowDTO?): NutrientLatestBreakdown {
    val latest = series?.latestNonEmptyDay
    val matching = row?.takeIf { latest == null || latest.day == it.latestDay }
    val unit = series?.unit ?: row?.unit ?: ""
    val bySource = latest?.bySource ?: matching?.latestBySource
    return NutrientLatestBreakdown(
        parts = bySource?.visibleParts.orEmpty().map { NutrientSourcePart(source = it.source, amount = it.amount, unit = unit) },
        upperLimitNote = NutrientDisplay.upperLimitNote(
            above = latest?.aboveUpperLimit ?: matching?.latestAboveUpperLimit,
            limit = series?.upperLimit ?: row?.upperLimit,
        ),
    )
}
