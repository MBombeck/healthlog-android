package dev.healthlog.android.models

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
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

    /** Whether the clock there shows another time than the one of the profile. Paris and Berlin are not away from each other. */
    fun isAway(zone: ZoneId, at: Instant, device: ZoneId = HLClock.zone()): Boolean = zone.rules.getOffset(at) != device.rules.getOffset(at)

    fun awayZone(identifier: String?, at: Instant, device: ZoneId = HLClock.zone()): ZoneId? =
        zone(identifier)?.takeIf { isAway(it, at = at, device = device) }

    /** "New York" for `America/New_York`. A zone without a place is called by its distance; the sign in `Etc/GMT+4` says the opposite. */
    fun placeName(zone: ZoneId): String {
        val hasPlace = '/' in zone.id && !zone.id.startsWith("Etc/")
        if (hasPlace) return zone.id.substringAfterLast('/').replace('_', ' ')
        val offset = zone.rules.takeIf { it.isFixedOffset }?.getOffset(Instant.EPOCH) ?: return zone.id
        return if (offset.totalSeconds == 0) "UTC" else "UTC${offset.id}"
    }

    internal fun needsNote(at: Instant, zone: ZoneId, now: Instant, device: ZoneId): Boolean = isAway(zone, now, device) || isAway(zone, at, device)

    /**
     * "New York, 12:05", the place of the profile and the time there now. It
     * stands beside a time that is entered, where the phone shows another one,
     * now or at the moment [at] that is chosen: Phoenix and Denver differ in summer only.
     */
    fun note(at: Instant, zone: ZoneId = HLClock.zone(), now: Instant = HLClock.now(), device: ZoneId = HLClock.deviceZone()): String? {
        if (!needsNote(at, zone, now, device)) return null
        val clock = HLTimeFormat.current(UserDefaults.standard).formattingLocale
        return "${placeName(zone)}, ${HLTimeFormat.shortTime(now, locale = clock, timeZone = zone)}"
    }
}
