package dev.healthlog.android.screens.mood

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.MoodAnalyticsEnrichment
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.services.MoodAnalysisCache
import dev.healthlog.android.util.Calendar
import java.time.Instant

/** Everything an analysis depends on. The same key has the same answer. */
data class MoodAnalysisKey(
    /** Of the entries, so nobody compares ten thousand of them. */
    val revision: Int,
    val scope: MoodAnalysisRequest.Scope,
    /** Null for everything there is. */
    val periodDays: Int?,
    val dayStart: Instant,
    val calendar: Calendar,
    val enrichment: MoodAnalyticsEnrichment?,
) {
    val timeZoneIdentifier: String
        get() = calendar.timeZone.id
}

/** One finished analysis with all a page draws from it. */
data class MoodAnalysisSnapshot(
    val key: MoodAnalysisKey,
    val insights: MoodInsights,
    /** Sorted. */
    val trend: List<MoodTrendChart.Entry>,
    val trendSeries: MoodTrendSeries,
)

/** Shows an analysis only while it still answers the question the page asks. */
class MoodAnalysisPresenter {
    /** Null until the first one is there. */
    var windowed: MoodAnalysisSnapshot? by mutableStateOf(null)
        private set
    var fullHistory: MoodAnalysisSnapshot? by mutableStateOf(null)
        private set
    private var adoptedWindowed: MoodAnalysisKey? = null
    private var adoptedFullHistory: MoodAnalysisKey? = null

    fun adopt(windowed: MoodAnalysisKey, fullHistory: MoodAnalysisKey?) {
        adoptedWindowed = windowed
        adoptedFullHistory = fullHistory
    }

    /** A cancelled load never gets here. */
    fun publish(snapshot: MoodAnalysisSnapshot): Boolean {
        when (snapshot.key.scope) {
            MoodAnalysisRequest.Scope.windowed -> {
                if (snapshot.key != adoptedWindowed) return false
                windowed = snapshot
            }
            MoodAnalysisRequest.Scope.fullHistory -> {
                if (snapshot.key != adoptedFullHistory) return false
                fullHistory = snapshot
            }
        }
        return true
    }

    /** Asks, calculates beside the main thread and shows what is still asked for. */
    suspend fun load(
        windowed: MoodAnalysisKey,
        fullHistory: MoodAnalysisKey?,
        entries: List<MoodEntry>,
        engine: MoodAnalysisEngine,
        cache: MoodAnalysisCache,
    ) {
        adopt(windowed, fullHistory)
        publish(cache.snapshot(windowed, entries, engine))
        if (fullHistory != null) publish(cache.snapshot(fullHistory, entries, engine))
    }
}
// omitted: calendarIdentifier: the app has one calendar, the gregorian one
