package dev.healthlog.android.screens.mood

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.hlJson
import org.junit.Test

/** The means, the trend and the tags of the mood page against the answers of the Swift code, over both changes of the clocks. */
class MoodVectorTest {
    @Test
    fun insights() = compare("mood", "insights") { row ->
        val calendar = Calendar(row.zone())
        val entries = hlJson.decodeFromString<List<MoodEntry>>(row.text("entries"))
        val result = MoodInsights.compute(
            entries, now = row.instant("now"), calendar = calendar,
            enrichment = row.textOrNull("analytics")?.let { hlJson.decodeFromString<MoodAnalyticsEnrichment>(it) },
            windowDays = row.numberOrNull("window")?.toInt(),
        )
        val series = MoodTrendSeries.of(entries.mapNotNull { entry -> entry.score?.let { MoodTrendChart.Entry(entry.recordedAt, it) } }, calendar)
        mapOf(
            "days" to result.dailyAverages.map { listOf(it.day, it.average, it.sampleCount) },
            "latest" to result.latestScore,
            "mean" to result.mean,
            "avg30" to result.avg30,
            "prior" to result.avg30PriorPeriod,
            "slopes" to listOf(result.slope7, result.slope30, result.slope90),
            "direction" to result.trendDirection?.rawValue,
            "tags" to result.tagDeltas.map { listOf(it.tag, it.average, it.delta, it.count) },
            "count" to result.entryCount,
            "daily" to series.daily.map { listOf(it.date, it.score) },
            "week" to series.movingAverage.map { listOf(it.date, it.score) },
            "trendMean" to series.mean,
        )
    }
}
