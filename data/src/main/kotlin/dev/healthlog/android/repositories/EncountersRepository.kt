package dev.healthlog.android.repositories

import dev.healthlog.android.models.DayNotableWindow
import dev.healthlog.android.models.UpcomingEncounters
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** The next visit on the page for check-ups. Kept nowhere: it depends on today, and visits are booked on the web at any time. */
class EncountersRepository(private val api: APIClientProtocol) {
    suspend fun upcoming(): UpcomingEncounters = api.send(
        APIRequest.get<UpcomingEncounters>("/api/encounters", query = listOf("status" to "PLANNED", "limit" to "$upcomingLimit")),
    )

    /** Without dates: the server takes the window of the next visit. */
    suspend fun notableSinceLastVisit(): DayNotableWindow = api.send(APIRequest.get<DayNotableWindow>("/api/day/notable"))

    companion object {
        /** One is shown. A few more let a notification name another. */
        const val upcomingLimit = 10
    }
}
