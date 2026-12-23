package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.AIInsightResponse
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/**
 * What the server worked out over every metric. The metric page reads the
 * digest: the category of the blood pressure, its share in the target and the
 * comparison with the weight. Numbers of the server and no words of a model,
 * so no consent is asked for.
 */
class InsightsStore(private val repo: MetricInsightsRepository) : LogoutClearable {
    var comprehensive: AIInsightResponse? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** Counts the sign-outs, so an answer that comes after one is dropped. */
    private var generation = 0

    val digest: ComprehensiveDigest?
        get() = comprehensive?.digest

    /** The stored answer first, as for the summary of the page, so both share one request. */
    suspend fun load() {
        val asked = generation
        isLoading = true
        error = null
        try {
            val answer = repo.comprehensiveDigest()
            if (asked == generation) comprehensive = answer
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            // What was there stays.
            if (asked == generation) error = failure.asHLError()
        } finally {
            if (asked == generation) isLoading = false
        }
    }

    override fun clearOnLogout() {
        generation += 1
        comprehensive = null
        isLoading = false
        error = null
    }
}

// omitted: insights, cards, correlations, generate and everything the overview shows: the Insights package
// omitted: briefing, feedbackSubmitted, hasDeliveredCards, hasSettledOnce, isInitialSkeletonVisible, isShowingStaleCache: the Insights package
// omitted: lastFetched, lastUpdatedAt, refresh, sortedRecommendations, submitFeedback: the Insights package
