package dev.healthlog.android.repositories

import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** Blood pressure by the part of the day. */
class BloodPressureTimeOfDayRepository(private val api: APIClientProtocol) {
    /** [days] is the range of the chart, so both show the same. */
    suspend fun fetch(days: Int): BloodPressureTimeOfDay = api.send(
        APIRequest.get<BloodPressureTimeOfDay>(
            "/api/measurements/blood-pressure/time-of-day", query = listOf("days" to "${days.coerceIn(daysRange)}"),
        ),
    )

    companion object {
        /** The first server with the route. */
        const val minimumServerVersion = "1.47.0"
        val daysRange: IntRange = 1..3650
    }
}
