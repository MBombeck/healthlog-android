package dev.healthlog.android.services

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * Which slot of the server a reminder that rang stands for.
 *
 * Reminders ring on the clock of the phone, the server keeps every slot in the
 * zone of the account. At home both agree. After a flight to the west the
 * 08:00 reminder rings hours after the account's 08:00 slot, and a dose booked
 * at that moment would miss the slot and leave it open.
 */
object MedicationReminderSlot {
    /** Seconds. Farther back it is no longer obviously the same dose. */
    const val maxLookback = 12.0 * 60 * 60

    /**
     * The moment in the account's zone with the same time on the clock, on the
     * latest day where it does not lie ahead. The server puts no dose onto a
     * slot to come, so after a flight to the east the moment itself stays.
     */
    fun accountSlot(
        deliveredAt: Instant,
        deviceTimeZone: ZoneId = HLClock.deviceZone(),
        accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.account,
    ): Instant {
        if (sameOffset(deliveredAt, deviceTimeZone, accountTimeZone)) return deliveredAt
        val clock = deliveredAt.atZone(deviceTimeZone)
        val account = Calendar(accountTimeZone)
        val accountDay = account.startOfDay(deliveredAt)
        for (dayOffset in listOf(0, -1)) {
            val candidate = account.dateBySettingTime(clock.hour, clock.minute, of = account.dateByAddingDays(dayOffset, to = accountDay))
            val slot = candidate.plusSeconds(clock.second.toLong()).plusNanos(clock.nano.toLong())
            val lead = deliveredAt.timeIntervalSince(slot)
            if (lead >= 0 && lead <= maxLookback) return slot
        }
        return deliveredAt
    }

    // MARK: - One zone for the booking

    /** What a dose from a reminder sends: the slot it names and, away from the account's zone, the pin onto that slot. */
    data class Booking(
        val scheduledFor: Instant,
        /** `forceSlotInstant`. Null at home, where the server finds the slot by `takenAt`. */
        val pin: Instant?,
    ) {
        /** Pinned, the moment of the dose. Otherwise the slot, but never later than now. */
        fun takenAt(now: Instant): Instant = if (pin == null) minOf(scheduledFor, now) else now
    }

    /**
     * The reminders stay on the clock of the phone, because the dose is taken
     * when it rings. The booking is what moves: onto the slot of the account
     * with the same time on the clock, the one nearest to it. The server checks
     * that it is a slot and refuses one that another dose holds.
     */
    fun booking(
        deliveredAt: Instant,
        deviceTimeZone: ZoneId = HLClock.deviceZone(),
        accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.account,
    ): Booking {
        val pin = foreignZonePin(deliveredAt, deviceTimeZone, accountTimeZone) ?: return Booking(scheduledFor = deliveredAt, pin = null)
        return Booking(scheduledFor = pin, pin = pin)
    }

    /** Null when both zones agree or nothing lies near enough. */
    fun foreignZonePin(deliveredAt: Instant, deviceTimeZone: ZoneId, accountTimeZone: ZoneId): Instant? {
        if (sameOffset(deliveredAt, deviceTimeZone, accountTimeZone)) return null
        val clock = Calendar(deviceTimeZone)
        val account = Calendar(accountTimeZone)
        val accountDay = account.startOfDay(deliveredAt)
        val nearest = listOf(-1, 0, 1)
            .map { account.dateBySettingTime(clock.hour(deliveredAt), clock.minute(deliveredAt), of = account.dateByAddingDays(it, to = accountDay)) }
            .minBy { abs(it.timeIntervalSince(deliveredAt)) }
        return nearest.takeIf { abs(it.timeIntervalSince(deliveredAt)) <= maxLookback }
    }

    private fun sameOffset(at: Instant, one: ZoneId, other: ZoneId): Boolean = one.rules.getOffset(at) == other.rules.getOffset(at)
}
