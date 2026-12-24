package dev.healthlog.android.repositories

import dev.healthlog.android.models.DawarichStatus
import dev.healthlog.android.models.DayMovement
import dev.healthlog.android.models.DayMovementPayload
import dev.healthlog.android.models.DayRead
import dev.healthlog.android.models.DayWeather
import dev.healthlog.android.models.MovementBlockAbsent
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** What the section "out and about" reads. */
class MovementRepository(private val api: APIClientProtocol) {
    suspend fun status(): DawarichStatus = api.send(APIRequest.get<DawarichStatus>("/api/dawarich/status"))

    suspend fun movement(on: String): DayMovement? = day(on).movement

    /** The weather of the day alone, for a person without Dawarich: a missing movement says nothing about the weather. */
    suspend fun weather(on: String): DayWeather? = api.send(APIRequest.get<DayMovementPayload>("/api/day/$on")).weather

    /** Fails with [MovementBlockAbsent] on a server that has no movement. */
    suspend fun day(on: String): DayRead {
        val payload = api.send(APIRequest.get<DayMovementPayload>("/api/day/$on"))
        if (!payload.blockPresent) throw MovementBlockAbsent()
        return DayRead(movement = payload.movement, weather = payload.weather)
    }
}
// omitted: integrationEntry: the page of the connections, with the settings
