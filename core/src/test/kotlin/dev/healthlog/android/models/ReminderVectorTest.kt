package dev.healthlog.android.models

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.services.MedicationReminderSlot
import dev.healthlog.android.widgetshared.MedicationReminderClock
import org.junit.Test

/** When the phone rings and which slot an answer names, against the iOS code: seven pairs of zones, both nights on which the clocks change. */
class ReminderVectorTest {
    @Test
    fun `which slot a dose from a reminder books`() = compare("reminders", "bookings") { row ->
        val at = row.instant("at")
        val device = row.zone("device")
        val account = row.zone("account")
        val booking = MedicationReminderSlot.booking(at, deviceTimeZone = device, accountTimeZone = account)
        mapOf(
            "scheduledFor" to booking.scheduledFor,
            "pin" to booking.pin,
            "takenAt" to booking.takenAt(now = at.plusSeconds(90 * 60)),
            "takenEarly" to booking.takenAt(now = at.minusSeconds(90 * 60)),
            "rings" to MedicationReminderClock(account = account, device = device).rings(slot = at),
        )
    }

    @Test
    fun `which settled dose silences which reminder`() = compare("reminders", "resolved") { row ->
        val slots = listOf(ResolvedSlot(medicationId = "m1", scheduledAt = row.instant("slot")))
        mapOf("resolved" to MedicationReminderCompletion.occurrenceIsResolved("m1", row.instant("at"), slots, row.zone("device"), row.zone("account")))
    }

    /** Living in the zone of the phone, and landed there an hour ago. */
    @Test
    fun `what rings in the next two days, and for which slot`() = compare("reminders", "alarms", "plan") { row ->
        val medication = row.medication()
        val account = row.zone("account")
        val alarms = DoseAlarmPlan.plan(
            listOf(medication),
            now = row.instant("now"),
            deviceTimeZone = row.zone("device"),
            accountTimeZone = account,
            travels = listOfNotNull(row.instantOrNull("landed")?.let { MedicationReminderClock.Travel(at = it, from = account.id) }),
            resolved = listOf(ResolvedSlot(medicationId = "m1", scheduledAt = row.instant("slot"))),
        )
        mapOf(
            "reminds" to MedicationReminderDeliveryPolicy.plansLocalReminder(medication),
            "rings" to alarms.map { it.occurrence },
            "slots" to alarms.map { it.slot },
        )
    }
}
