package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** The one place the analysis is calculated. A test puts its own in. */
class MoodAnalysisEngine(
    val isCached: (MoodAnalysisRequest) -> Boolean = { false },
    val compute: (MoodAnalysisRequest) -> MoodInsights,
) {
    /** What is there already is handed back as it is. */
    fun insights(request: MoodAnalysisRequest, resident: MoodInsights? = null): MoodInsights = resident ?: compute(request)

    companion object {
        val live = MoodAnalysisEngine {
            MoodInsights.compute(it.entries, now = it.now, calendar = it.calendar, enrichment = it.enrichment, windowDays = it.windowDays)
        }
    }
}

class MoodAnalysisRequest(
    val entries: List<MoodEntry>,
    val scope: Scope,
    /** Every window counts back from here. */
    val now: Instant = HLClock.now(),
    val calendar: Calendar = Calendar.current,
    val enrichment: MoodAnalyticsEnrichment? = null,
    val windowDays: Int? = null,
) {
    /** What the period cuts, or everything there is. */
    enum class Scope { windowed, fullHistory }
}
// omitted: measure, interval: signposts for Instruments, a tool of iOS
// omitted: moodAnalysisHit, moodAnalysisCold: signposts for Instruments, a tool of iOS
