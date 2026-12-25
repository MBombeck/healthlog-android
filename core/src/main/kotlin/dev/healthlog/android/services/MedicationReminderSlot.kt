package dev.healthlog.android.services

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationReminderClock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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
     * when it rings. The booking is what moves: away from home it pins the dose
     * onto the account slot with the same day and time on the clock. The server
     * checks that it is a slot and refuses one that another dose holds.
     *
     * [plannedSlot] is the slot the plan gave this reminder. It is booked as it
     * is, also after a flight the plan knew nothing of; only one an older build
     * set comes without it.
     */
    fun booking(
        deliveredAt: Instant,
        plannedSlot: Instant? = null,
        deviceTimeZone: ZoneId = HLClock.deviceZone(),
        accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.account,
    ): Booking {
        if (plannedSlot != null) {
            val isAway = MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone).differs(at = deliveredAt) ||
                abs(plannedSlot.timeIntervalSince(deliveredAt)) > MedicationReminderCompletion.driftTolerance
            return Booking(scheduledFor = plannedSlot, pin = plannedSlot.takeIf { isAway })
        }
        val pin = foreignZonePin(deliveredAt, deviceTimeZone, accountTimeZone) ?: return Booking(scheduledFor = deliveredAt, pin = null)
        return Booking(scheduledFor = pin, pin = pin)
    }

    /**
     * The account slot of a reminder without one, delivered away from home: the
     * day and time the phone shows, on the account's clock, without the seconds
     * a delivery may lag. Null when both clocks agree.
     */
    fun foreignZonePin(deliveredAt: Instant, deviceTimeZone: ZoneId, accountTimeZone: ZoneId): Instant? {
        val clock = MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone)
        if (!clock.differs(at = deliveredAt)) return null
        return clock.slot(ringing = deliveredAt).truncatedTo(ChronoUnit.MINUTES)
    }
}
