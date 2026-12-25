package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderSlot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.widgetshared.MedicationReminderClock
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/** A dose and the moment the phone rings for it. */
@Serializable
data class DoseAlarm(
    val medicationId: String,
    /** The time of the dose, on the clock of this phone. */
    val occurrence: WireDate,
    /** The same, or later when the person asked to be reminded again. */
    val ringsAt: WireDate,
    /** Until when a dose the phone could not ring for in time is still worth ringing. */
    val closesAt: WireDate,
    val isCritical: Boolean = false,
    /** The server's slot it rings for, what an answer names. Null in the file of an older build. */
    val slot: WireDate? = null,
) {
    val isSnoozed: Boolean
        get() = ringsAt != occurrence

    /** One ring of one dose. */
    val key: String
        get() = "$doseKey@${ringsAt.epochSecond}"

    /** One dose, however often it rings and wherever the phone is. Names its notification. At home the slot is the moment it rings. */
    val doseKey: String
        get() = "$medicationId@${(slot ?: occurrence).epochSecond}"

    /** Which slot an answer to it names: the one it was planned for, also after a flight the plan knew nothing of. */
    fun booking(deviceTimeZone: ZoneId = HLClock.deviceZone(), accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.current): MedicationReminderSlot.Booking =
        MedicationReminderSlot.booking(occurrence, plannedSlot = slot, deviceTimeZone = deviceTimeZone, accountTimeZone = accountTimeZone)
}

/** "Remind me later" for one dose. */
@Serializable
data class DoseSnooze(val alarm: DoseAlarm, val until: WireDate)

/**
 * Which alarms have to stand now. A pure function of what is known, made anew
 * whenever something changes: nothing hangs on the alarm before it, so a gap
 * never silences what comes after.
 *
 * iOS shares 64 requests between all medications and lets the system repeat
 * what it can. Android knows no repeating alarm that is on time and has room
 * for 500, so here every dose of the next two days stands on its own.
 */
object DoseAlarmPlan {
    /** Seconds. Every ring and every hourly refresh plans again. */
    const val horizon = 48.0 * 60 * 60

    /** Far below the 500 alarms Android allows an app. */
    const val limit = 200

    /** Doses of one entry that are looked at, however dense or settled they are. */
    private const val stepsPerEntry = 400

    fun plan(
        medications: List<Medication>,
        now: Instant,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
        /** The phone's last trips, see [DeviceZoneHistory]. */
        travels: List<MedicationReminderClock.Travel> = emptyList(),
        resolved: List<MedicationReminderCompletion.ResolvedSlot> = emptyList(),
        snoozes: List<DoseSnooze> = emptyList(),
        isCritical: (Medication) -> Boolean = { it.criticalAlarmEnabled == true },
    ): List<DoseAlarm> {
        val clock = MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone, travels = travels)
        val planned = medications.filter { MedicationReminderDeliveryPolicy.plansLocalReminder(it) }
        val settled = { alarm: DoseAlarm -> isResolved(alarm, resolved, deviceTimeZone, accountTimeZone) }
        val doses = planned.flatMap { medication ->
            medication.schedule.entries
                .flatMap { entry -> upcoming(entry, medication, now, clock, isCritical(medication), settled) }
                // Two entries that mean the same minute are one dose, as in today's list.
                .distinctBy { (it.slot ?: it.occurrence).truncatedTo(ChronoUnit.MINUTES) }
        }
        val again = snoozes.mapNotNull { snooze ->
            val medication = planned.firstOrNull { it.id == snooze.alarm.medicationId } ?: return@mapNotNull null
            snooze.alarm.copy(ringsAt = snooze.until, isCritical = isCritical(medication)).takeIf { it.ringsAt > now && !settled(it) }
        }
        return (doses + again).sortedWith(compareBy({ it.ringsAt }, { it.medicationId })).take(limit)
    }

    /** Every dose up to [horizon], and the next one also beyond it, so a weekly dose stands whatever happens to the refresh. */
    private fun upcoming(
        entry: ScheduleEntry,
        medication: Medication,
        now: Instant,
        clock: MedicationReminderClock,
        isCritical: Boolean,
        isSettled: (DoseAlarm) -> Boolean,
    ): List<DoseAlarm> {
        val context = MedicationRecurrenceEngine.Context(medication = medication, timeZone = clock.account, now = now)
        val end = now.addingTimeInterval(horizon)
        val found = mutableListOf<DoseAlarm>()
        var after = now
        repeat(stepsPerEntry) {
            val next = clock.nextDose(after = after, entry = entry, context = context, now = now) ?: return found
            if (next.rings > end && found.isNotEmpty()) return found
            val alarm = DoseAlarm(
                medicationId = medication.id,
                occurrence = next.rings,
                ringsAt = next.rings,
                closesAt = next.rings.plusSeconds(MedicationRecurrenceEngine.graceSeconds(entry)),
                isCritical = isCritical,
                slot = next.slot,
            )
            if (!isSettled(alarm)) found += alarm
            after = next.rings
        }
        return found
    }

    /** Whether the dose was taken or skipped already, here or elsewhere. */
    fun isResolved(
        alarm: DoseAlarm,
        resolved: List<MedicationReminderCompletion.ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
    ): Boolean = MedicationReminderCompletion.occurrenceIsResolved(alarm.medicationId, alarm.occurrence, resolved, deviceTimeZone, accountTimeZone, plannedSlot = alarm.slot)

    /**
     * The list as it is after the doses taken on this phone. A plan that counts
     * from the last dose would otherwise stand still until the server answers.
     */
    fun applyingOwnTakes(medications: List<Medication>, takes: List<ResolvedDose>): List<Medication> = medications.map { medication ->
        val last = takes.filter { it.medicationId == medication.id && it.wasTaken }.mapNotNull { it.takenAt }.maxOrNull() ?: return@map medication
        if (medication.lastTakenAt != null && medication.lastTakenAt >= last) medication else medication.copy(lastTakenAt = last)
    }
}
