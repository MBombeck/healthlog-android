package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderSlot
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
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
    /** The time comes from the server itself and is its slot as it stands. */
    val isServerSlot: Boolean = false,
) {
    val isSnoozed: Boolean
        get() = ringsAt != occurrence

    /** One ring of one dose. */
    val key: String
        get() = "$medicationId@${occurrence.epochSecond}@${ringsAt.epochSecond}"

    /** One dose, however often it rings. Names its notification. */
    val doseKey: String
        get() = "$medicationId@${occurrence.epochSecond}"

    /** Which slot an answer to it names. The server's own time stands as it is, one from the plan moves into the zone of the account. */
    fun booking(deviceTimeZone: ZoneId = HLClock.zone(), accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.current): MedicationReminderSlot.Booking =
        if (isServerSlot) {
            MedicationReminderSlot.Booking(scheduledFor = occurrence, pin = null)
        } else {
            MedicationReminderSlot.booking(occurrence, deviceTimeZone, accountTimeZone)
        }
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
        resolved: List<MedicationReminderCompletion.ResolvedSlot> = emptyList(),
        snoozes: List<DoseSnooze> = emptyList(),
        isCritical: (Medication) -> Boolean = { it.criticalAlarmEnabled == true },
    ): List<DoseAlarm> {
        val planned = medications.filter { MedicationReminderDeliveryPolicy.plansLocalReminder(it) }
        val settled = { alarm: DoseAlarm -> isResolved(alarm, resolved, deviceTimeZone, accountTimeZone) }
        val doses = planned.flatMap { medication ->
            medication.schedule.entries
                .flatMap { entry -> upcoming(entry, medication, now, deviceTimeZone, accountTimeZone, isCritical(medication), settled) }
                // Two entries that mean the same minute are one dose, as in today's list.
                .distinctBy { it.occurrence.truncatedTo(ChronoUnit.MINUTES) }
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
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
        isCritical: Boolean,
        isSettled: (DoseAlarm) -> Boolean,
    ): List<DoseAlarm> {
        val context = MedicationRecurrenceEngine.Context(medication = medication, timeZone = deviceTimeZone, now = now)
        fun alarm(at: Instant, closesAt: Instant, isServerSlot: Boolean) = DoseAlarm(
            medicationId = medication.id, occurrence = at, ringsAt = at, closesAt = closesAt, isCritical = isCritical, isServerSlot = isServerSlot,
        )
        if (entry.unreadRule != null) {
            // The app reads "every third day" as "daily". Only the server knows the days: it names one dose, and with it the
            // day of every later time of this entry. That holds until it names another; the days between have none.
            val named = context.serverNextDueAt ?: return emptyList()
            val account = Calendar(accountTimeZone)
            val ofTheDay = entry.effectiveTimes.map { account.dateBySettingTime(it.hour, it.minute, of = named) }
            val doses = if (named in ofTheDay) ofTheDay.filter { it >= named }.distinct().sorted() else listOf(named)
            val grace = MedicationRecurrenceEngine.graceSeconds(entry)
            return doses.filter { it > now }.map { alarm(it, closesAt = it.plusSeconds(grace), isServerSlot = true) }.filterNot(isSettled)
        }
        val end = now.addingTimeInterval(horizon)
        var serverSlot: Instant? = null
        val found = mutableListOf<DoseAlarm>()
        var after = now
        repeat(stepsPerEntry) {
            val next = MedicationRecurrenceEngine.nextOccurrence(after = after, entry = entry, context = context) ?: return found
            if (next.at > end && found.isNotEmpty()) return found
            // Only where the engine takes the server's time. A daily dose may happen to fall on it: 14:00 in Berlin is 08:00 in New York.
            val isServerSlot = next.at == context.serverNextDueAt && MedicationRecurrenceEngine.isSingleSlotCadence(entry.cadence, oneShot = context.oneShot)
            val alarm = alarm(next.at, closesAt = next.graceUntil, isServerSlot = isServerSlot)
            // The same dose once more, by the clock of the phone.
            val isRepeated = !isServerSlot && serverSlot != null && alarm.booking(deviceTimeZone, accountTimeZone).scheduledFor == serverSlot
            if (!isRepeated && !isSettled(alarm)) found += alarm
            if (isServerSlot) serverSlot = next.at
            // With one dose a day the day is over with it. With several the later ones still come.
            after = if (isServerSlot && entry.timesOfDay.size <= 1) endOfItsDay(next.at, accountTimeZone, deviceTimeZone) else next.at
        }
        return found
    }

    /**
     * The server's time and the clock of the phone name the same dose twice where
     * the phone is west of the account: 08:00 in Berlin is 02:00 in New York, and
     * at 08:00 there the plan has it once more. So its day is over with it.
     */
    private fun endOfItsDay(slot: Instant, accountTimeZone: ZoneId, deviceTimeZone: ZoneId): Instant =
        maxOf(slot, slot.atZone(accountTimeZone).toLocalDate().plusDays(1).atStartOfDay(deviceTimeZone).toInstant().minusSeconds(1))

    /** Whether the dose was taken or skipped already, here or elsewhere. */
    fun isResolved(
        alarm: DoseAlarm,
        resolved: List<MedicationReminderCompletion.ResolvedSlot>,
        deviceTimeZone: ZoneId,
        accountTimeZone: ZoneId,
    ): Boolean = MedicationReminderCompletion.occurrenceIsResolved(alarm.medicationId, alarm.occurrence, resolved, deviceTimeZone, accountTimeZone)

    /**
     * The list as it is after the doses taken on this phone. A plan that counts
     * from the last dose would otherwise stand still until the server answers.
     */
    fun applyingOwnTakes(medications: List<Medication>, takes: List<ResolvedDose>): List<Medication> = medications.map { medication ->
        val last = takes.filter { it.medicationId == medication.id && it.wasTaken }.mapNotNull { it.takenAt }.maxOrNull() ?: return@map medication
        if (medication.lastTakenAt != null && medication.lastTakenAt >= last) medication else medication.copy(lastTakenAt = last)
    }
}
