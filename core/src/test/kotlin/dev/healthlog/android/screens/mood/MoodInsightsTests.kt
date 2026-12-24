package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.services.MoodAnalysisCache
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.hlJson
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/MoodInsightsTests.swift. */
class MoodInsightsTests {
    private val calendar = Calendar(ZoneOffset.UTC)
    private val now = Instant.ofEpochSecond(1_700_000_000)
    private val today = now.truncatedTo(ChronoUnit.DAYS)
    private var made = 0

    private fun entry(score: Int, daysAgo: Int, tags: List<String> = emptyList()) =
        MoodEntry(id = "mood-${made++}", recordedAt = today.minus(Duration.ofDays(daysAgo.toLong())).plus(Duration.ofHours(12)), score = score, tags = tags)

    private fun insights(entries: List<MoodEntry>, enrichment: MoodAnalyticsEnrichment? = null, at: Instant = now) =
        MoodInsights.compute(entries = entries, now = at, calendar = calendar, enrichment = enrichment)

    @Test
    fun dailyAverageCollapsesSameDay() {
        val daily = MoodInsights.makeDailyAverages(entries = listOf(entry(2, 0), entry(4, 0), entry(5, 1)), calendar = calendar)
        assertEquals(listOf(5.0, 3.0), daily.map { it.average })
        assertEquals(2, daily.last().sampleCount)
    }

    @Test
    fun latestScore() = assertEquals(4, insights(listOf(entry(1, 5), entry(4, 0), entry(2, 2))).latestScore)

    @Test
    fun meanOverDailyAverages() = assertEquals(4.0, insights(listOf(entry(2, 0), entry(4, 0), entry(5, 1))).mean ?: 0.0, 0.0)

    @Test
    fun priorPeriodMean() {
        val insight = insights(listOf(entry(5, 1), entry(2, 45)))
        assertEquals(5.0, insight.avg30 ?: 0.0, 0.0)
        assertEquals(2.0, insight.avg30PriorPeriod ?: 0.0, 0.0)
    }

    @Test
    fun enrichmentOverride() {
        val server = MoodAnalyticsEnrichment(slope7 = 0.99, slope30 = 0.5, slope90 = 0.1, avg30LastMonth = 1.2, avg30LastYear = null)
        val insight = insights(listOf(entry(3, 0), entry(4, 1)), enrichment = server)
        assertEquals(0.99, insight.slope7 ?: 0.0, 0.0)
        assertEquals(1.2, insight.avg30PriorPeriod ?: 0.0, 0.0)
    }

    @Test
    fun enrichmentDecode() {
        val server = hlJson.decodeFromString<MoodAnalyticsEnrichment>("""{ "entries": [], "summary": { "slope7": 0.12, "slope30": -0.03, "avg30LastMonth": 3.4 } }""")
        assertEquals(listOf(0.12, -0.03, null, 3.4), listOf(server.slope7, server.slope30, server.slope90, server.avg30LastMonth))
    }

    /** The slope is the server's. Without it there is none, whatever the entries look like. */
    @Test
    fun noClientSlope() {
        val insight = insights((0 until 7).map { entry((5 - it).coerceIn(1, 5), daysAgo = it) })
        assertNull(insight.slope7)
        assertNull(insight.slope30)
        assertNull(insight.trendDirection)
    }

    @Test
    fun tagDeltaGating() {
        val entries = (0..2).map { entry(5, it, listOf("Sport")) } + (3..5).map { entry(1, it, listOf("Stress")) } + entry(3, 6, listOf("Rare"))
        assertEquals(setOf("Sport", "Stress"), insights(entries).tagDeltas.map { it.tag }.toSet())
    }

    @Test
    fun tagDeltaSkipsNotePrefix() = assertTrue(insights((0 until 4).map { entry(5, it, listOf("note:hidden")) }).tagDeltas.isEmpty())

    @Test
    fun cachedSnapshotEqualsTheEngineResult() = runBlocking {
        val entries = (0 until 14).flatMap { day -> listOf(entry(1 + day % 5, day, listOf("work")), entry(1 + day * 3 % 5, day, listOf("sleep"))) }
        val key = MoodAnalysisKey(revision = 3, scope = MoodAnalysisRequest.Scope.fullHistory, periodDays = null, dayStart = today, calendar = calendar, enrichment = null)
        val cache = MoodAnalysisCache()
        val first = cache.snapshot(key, entries = entries, engine = MoodAnalysisEngine.live)
        val second = cache.snapshot(key, entries = entries, engine = MoodAnalysisEngine.live)
        val reference = insights(entries, at = today)
        assertEquals(reference, first.insights)
        assertEquals(reference, second.insights)
        assertEquals(entries.size, first.trend.size)
        // The day decides, not the hour.
        assertEquals(reference, insights(entries, at = today.plusSeconds(23 * 3_600 + 3_599)))
    }
}
