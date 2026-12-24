package dev.healthlog.android.models

import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Puts every value of a whole day in the middle of that day on this device.
 *
 * The server sends such a value with the first moment of the day in the zone
 * of the [account]. West of it that is still the evening before, and axis,
 * callout, weeks and records all named the wrong day. A reading with a time of
 * its own stays where it is. After the cache: another zone later needs the
 * moment the server sent.
 */
fun MeasurementSeries.onDeviceDays(account: ZoneId, device: ZoneId): MeasurementSeries = copy(
    points = points.map { point ->
        val key = dayKey(point, account) ?: return@map point
        point.copy(at = LocalDate.parse(key).atTime(12, 0).atZone(device).toInstant(), dayKey = key)
    },
)

/** The server names a day in the id. A sum of a day it does not name begins at midnight sharp. */
private fun MeasurementSeries.dayKey(point: SeriesPoint, account: ZoneId): String? {
    if (point.id.startsWith(dayPrefix)) return point.id.removePrefix(dayPrefix).takeIf { ProfileDay.anchor(forKey = it) != null }
    if (!kind.isCumulative || point.at != startOfDay(point.at, account)) return null
    return ProfileDay.key(point.at, account)
}

private fun startOfDay(at: Instant, zone: ZoneId): Instant = ProfileDay.startOfDay(`for` = at, timeZone = zone)

private const val dayPrefix = "day:"
