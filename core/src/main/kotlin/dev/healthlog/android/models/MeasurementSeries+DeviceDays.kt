package dev.healthlog.android.models

import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Puts every value of a whole day on the start of that day on this device.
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
        point.copy(at = LocalDate.parse(key).atStartOfDay(device).toInstant(), dayKey = key)
    },
)

/** The server names a day in the id. A sum of a day it does not name begins at midnight sharp. */
private fun MeasurementSeries.dayKey(point: SeriesPoint, account: ZoneId): String? {
    if (point.id.startsWith(dayPrefix)) {
        val named = point.id.removePrefix(dayPrefix).take(10)
        return if (ProfileDay.anchor(forKey = named) == null) ProfileDay.key(point.at, account) else named
    }
    if (!kind.isCumulative || point.at != startOfDay(point.at, account)) return null
    return ProfileDay.key(point.at, account)
}

private fun startOfDay(at: Instant, zone: ZoneId): Instant = ProfileDay.startOfDay(`for` = at, timeZone = zone)

private const val dayPrefix = "day:"
