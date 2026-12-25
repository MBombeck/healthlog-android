package dev.healthlog.android.widgetshared

import dev.healthlog.android.util.WireDate
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/**
 * **A planned dose has two instants: the slot it belongs to and the moment it
 * rings.**
 *
 * The server keeps every slot on the account's clock. Reminders ring on the
 * phone's clock: the 08:00 dose rings at 08:00 where the person is. At home
 * both are one instant. Away they are hours apart, and code that held only one
 * of them had to guess the other: a dose planned at the server's next due date
 * rang at 02:00 in New York.
 *
 * This is the one translation. A plan reads its slots on the account's clock,
 * asks here when each rings, and carries both ([Dose]).
 */
data class MedicationReminderClock(
    val account: ZoneId,
    val device: ZoneId,
    /**
     * The phone's last changes of zone, oldest first. Without them a flight
     * east swallows a dose: its time where the phone landed has passed before
     * the phone arrived, and its time at home is still to come.
     */
    val travels: List<Travel> = emptyList(),
) {
    /** The moment this phone's reminders were first planned in another zone. */
    @Serializable
    data class Travel(
        val at: WireDate,
        /** The zone they were planned in until then. */
        val from: String,
    )

    /** Both clocks in one zone. */
    constructor(home: ZoneId) : this(account = home, device = home)

    /** One planned dose. */
    data class Dose(
        /** The server's slot, what a take or skip of this dose names. */
        val slot: Instant,
        /** When the phone rings for it. */
        val rings: Instant,
    )

    /**
     * When the dose of [slot] rings: the slot's wall-clock time on the device's
     * clock. If that moment had already passed when the phone arrived in this
     * zone, it never rang here; the dose keeps the moment it had before the
     * trip, which has rung already or is still to come.
     */
    fun rings(slot: Instant): Instant {
        var rings = sameWallClock(slot, from = account, to = travels.firstOrNull()?.zone ?: device)
        for ((index, travel) in travels.withIndex()) {
            val zone = travels.getOrNull(index + 1)?.zone ?: device
            val there = sameWallClock(slot, from = account, to = zone)
            if (there > travel.at) rings = there
        }
        return rings
    }

    /** The account's instant with the wall-clock time the device shows at [ringing]: the slot of a reminder that rang then. */
    fun slot(ringing: Instant): Instant = sameWallClock(ringing, from = device, to = account)

    /** Whether the two clocks show another time at [at]. */
    fun differs(at: Instant): Boolean = account.rules.getOffset(at) != device.rules.getOffset(at)

    private val Travel.zone: ZoneId
        get() = ZoneId.of(from)

    private companion object {
        fun sameWallClock(instant: Instant, from: ZoneId, to: ZoneId): Instant {
            if (from.rules.getOffset(instant) == to.rules.getOffset(instant)) return instant
            return instant.atZone(from).toLocalDateTime().truncatedTo(ChronoUnit.SECONDS).atZone(to).toInstant()
        }
    }
}
