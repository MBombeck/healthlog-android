package dev.healthlog.android.repositories

import dev.healthlog.android.models.TimelineLabRead
import dev.healthlog.android.models.TimelineRead
import dev.healthlog.android.models.TimelineZoom
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import java.time.Instant
import java.time.LocalTime

/** `GET /api/timeline`: the lanes, the lines, and the labs for the page of a metric. */
class TimelineRepository(private val api: APIClientProtocol) {
    /** Which markers there are, and the readings of one of them. Both ends are included. */
    suspend fun fetchLabs(from: String, to: String, markerKey: String?): TimelineLabRead {
        val query = listOfNotNull("zoom" to "range", "from" to from, "to" to to, markerKey?.takeIf(::isMarkerKey)?.let { "values" to it })
        return api.send(APIRequest.get<TimelineLabRead>("/api/timeline", query = query))
    }

    /** [values]: names of measurements, `MOOD`, `lab:<id>` and `symptom:<id>`. [from] and [to] count only for a range. */
    suspend fun fetchTimeline(zoom: TimelineZoom, from: String? = null, to: String? = null, values: List<String>): TimelineRead {
        val query = buildList {
            add("zoom" to zoom.rawValue)
            if (zoom == TimelineZoom.range && from != null && to != null) {
                add("from" to from)
                add("to" to to)
            }
            add("values" to sendableValueKeys(values).joinToString(","))
        }
        return api.send(APIRequest.get<TimelineRead>("/api/timeline", query = query))
    }

    companion object {
        /** The first with the lines of the labs. */
        const val minimumServerVersion = "1.46.3"

        /** The first with the page. */
        const val minimumTimelineServerVersion = "1.42.0"

        /** The server takes no longer window. */
        const val maximumWindowDays = 15 * 365

        /** Yes while nobody knows the version. */
        fun isTimelineAvailable(serverVersion: String?): Boolean =
            serverVersion == null || ServerVersionInfo(version = serverVersion).isAtLeast(minimumTimelineServerVersion)

        /** Each once. One wrong key and the server refuses the whole request, so none is sent. */
        fun sendableValueKeys(values: List<String>): List<String> =
            values.filter { isMarkerKey(it) || isSymptomKey(it) || isMeasurementName(it) }.distinct()

        private val wireId = Regex("[A-Za-z0-9_-]{1,64}")
        private val measurementName = Regex("[A-Z0-9_]{1,64}")

        fun isWireId(id: String): Boolean = wireId.matches(id)
        fun isSymptomKey(key: String): Boolean = key.startsWith("symptom:") && isWireId(key.removePrefix("symptom:"))
        fun isMarkerKey(key: String): Boolean = key.startsWith("lab:") && isWireId(key.removePrefix("lab:"))
        fun isMeasurementName(key: String): Boolean = measurementName.matches(key)

        fun dayKey(date: Instant, calendar: Calendar = Calendar.current): String = ProfileDay.key(date, timeZone = calendar.timeZone)

        /** Midday keeps the day in every zone the chart draws in. */
        fun date(fromDayKey: String, calendar: Calendar = Calendar.current): Instant? {
            val parts = fromDayKey.splitOmittingEmpty('-').mapNotNull { it.swiftInt() }
            if (parts.size != 3 || fromDayKey.length != 10) return null
            return Calendar.lenientDay(parts[0], parts[1], parts[2]).atTime(LocalTime.NOON).atZone(calendar.timeZone).toInstant()
        }
    }
}
