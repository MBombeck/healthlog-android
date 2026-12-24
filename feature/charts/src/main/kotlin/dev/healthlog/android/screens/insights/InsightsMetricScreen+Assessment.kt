package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.MetricStatusDTO
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** Every 4 seconds, 12 times: as long as the web waits for a text. */
internal val assessmentPollInterval: Duration = 4.seconds
internal const val assessmentPollMaxAttempts = 12

/**
 * The server's text about the metric. It answers at once with what it has and
 * writes a new one behind that; the page then asks again until the text is
 * there. Without the person's choice nothing is asked and nothing is shown.
 */
internal suspend fun InsightsMetricScreenState.loadAssessment() {
    if (!readsAssessment || !services.externalAIChosen()) {
        assessment = null
        return
    }
    assessmentLoading = true
    assessmentFailed = false
    try {
        val repo = services.metricInsightsRepo
        val locale = AppLanguage.current.serverCode
        val first = try {
            repo.fetchAssessment(kind, locale)
        } catch (_: HLError) {
            logAssessmentFailure(kind)
            assessment = null
            assessmentFailed = true
            return
        }
        assessment = first
        if (first?.isPreparing == true) pollUntilReady(repo, locale)
    } finally {
        assessmentLoading = false
    }
}

/** Ends with a finished text, with a failure or after the last attempt. */
private suspend fun InsightsMetricScreenState.pollUntilReady(repo: MetricInsightsRepository, locale: String) {
    repeat(assessmentPollMaxAttempts) {
        delay(assessmentPollInterval)
        val next: MetricStatusDTO = try {
            repo.pollAssessment(kind, locale)
        } catch (_: HLError) {
            logAssessmentFailure(kind)
            assessmentFailed = true
            return
        } ?: return
        assessment = next
        if (!next.isPreparing) {
            // So the next visit shows it at once.
            repo.cacheReadyAssessment(kind, locale, next)
            return
        }
    }
    if (assessment?.isPreparing == true) assessmentFailed = true
}

private fun logAssessmentFailure(kind: MetricKind) = HLLog.api.warning("InsightsMetric assessment fetch failed for ${kind.rawValue}")

// omitted: externalAIChosen: InsightsMetricServices.externalAIChosen
