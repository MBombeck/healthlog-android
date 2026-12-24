package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import kotlinx.serialization.Serializable

/** `GET /api/insights/rhythm-events`: what a device reported about the rhythm. The app repeats the word of the device and judges nothing. */
@Serializable
data class RhythmEventsDTO(val events: List<Event>, val hasEvents: Boolean) {
    @Serializable
    data class Event(
        val id: String,
        val type: String,
        /** The verdict of the device. Null: it gave none. */
        val classification: String? = null,
        val occurredAt: WireDate,
        val source: String? = null,
        val deviceType: String? = null,
    )
}
