package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachReadStrip
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** The usual range of a metric. Never stored: the answer moves with every reading and with the day. */
class CoachReadRepository(private val api: APIClientProtocol) {
    suspend fun fetch(metric: String): CoachReadStrip =
        api.send(APIRequest.get<CoachReadStrip>("/api/insights/coach-read", query = listOf("metric" to metric)))

    companion object {
        /** The server's name for the metrics whose page has the line. Kinds whose stored unit is not the shown one are left out. */
        fun metric(`for`: MetricKind): String? = when (`for`) {
            MetricKind.weight, MetricKind.bloodPressure, MetricKind.pulse, MetricKind.restingHeartRate, MetricKind.glucose,
            // Both ways of measuring it: the page shows the one of the account, and its usual range is of that one.
            MetricKind.hrv, MetricKind.hrvRMSSD,
            -> `for`.availabilitySummaryKey
            else -> null
        }
    }
}
