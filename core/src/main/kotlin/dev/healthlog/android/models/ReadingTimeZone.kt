package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId

/** The zone a reading was taken in. The server names one only when it is not the account's. */
object ReadingTimeZone {
    /** Null for nothing, and for a name this device does not know. */
    fun zone(identifier: String?): ZoneId? = try {
        identifier?.ifEmpty { null }?.let { ZoneId.of(it) }
    } catch (_: DateTimeException) {
        null
    }

    /** Whether the clock there shows another time. Paris and Berlin are not away from each other. */
    fun isAway(zone: ZoneId, at: Instant, device: ZoneId = HLClock.zone()): Boolean = zone.rules.getOffset(at) != device.rules.getOffset(at)

    fun awayZone(identifier: String?, at: Instant, device: ZoneId = HLClock.zone()): ZoneId? =
        zone(identifier)?.takeIf { isAway(it, at = at, device = device) }

    /** "New York" for `America/New_York`. */
    fun placeName(zone: ZoneId): String = zone.id.substringAfterLast('/').replace('_', ' ')
}
