package dev.healthlog.android.models

import dev.healthlog.android.services.MedicationReminderCompletion
import dev.healthlog.android.services.MedicationReminderSlot
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.widgetshared.MedicationReminderClock
import dev.healthlog.android.widgetshared.ResolvedDose
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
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
    fun booking(deviceTimeZone: ZoneId = HLClock.deviceZone(), accountTimeZone: ZoneId = ProfileTimeZoneBox.shared.account): MedicationReminderSlot.Booking =
        MedicationReminderSlot.booking(occurrence, plannedSlot = slot, deviceTimeZone = deviceTimeZone, accountTimeZone = accountTimeZone)
}

/** "Remind me later" for one dose. */
@Serializable
data class DoseSnooze(val alarm: DoseAlarm, val until: WireDate)

/**
 * The doses the server named for [medicationId] while its plan was [schedule]. Of another plan they say nothing. They
 * only ever add an alarm: a list that is old or empty takes none away.
 */
@Serializable
data class NamedDoses(val medicationId: String, val schedule: MedicationSchedule, val slots: List<WireDate>) {
    companion object {
        /** An answer without a dose leaves what was named before. */
        fun merged(before: List<NamedDoses>, new: List<NamedDoses>): List<NamedDoses> {
            val said = new.filter { it.slots.isNotEmpty() }
            return before.filter { old -> said.none { it.medicationId == old.medicationId } } + said
        }
    }
}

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
        named: List<NamedDoses> = emptyList(),
        isCritical: (Medication) -> Boolean = { it.criticalAlarmEnabled == true },
    ): List<DoseAlarm> {
        val clock = MedicationReminderClock(account = accountTimeZone, device = deviceTimeZone, travels = travels)
        val planned = medications.filter { MedicationReminderDeliveryPolicy.plansLocalReminder(it) }
        val settled = { alarm: DoseAlarm -> isResolved(alarm, resolved, deviceTimeZone, accountTimeZone) }
        val doses = planned.flatMap { medication ->
            val ofTheServer = named(medication, named, now, clock, isCritical(medication)).filterNot(settled)
            (ofTheServer + medication.schedule.entries.flatMap { upcoming(it, medication, now, clock, isCritical(medication), settled) })
                // Two entries that mean the same minute are one dose, as in today's list.
                .distinctBy { (it.slot ?: it.occurrence).truncatedTo(ChronoUnit.MINUTES) }
        }
        val again = snoozes.mapNotNull { snooze ->
            val medication = planned.firstOrNull { it.id == snooze.alarm.medicationId } ?: return@mapNotNull null
            snooze.alarm.copy(ringsAt = snooze.until, isCritical = isCritical(medication)).takeIf { it.ringsAt > now && !settled(it) }
        }
        return (doses + again).sortedWith(compareBy({ it.ringsAt }, { it.medicationId })).take(limit)
    }

    /**
     * Whether only the server knows when [entry] is due: the app cannot read its rule, or it counts from the last dose
     * beside another plan, and the last dose may have been one of that.
     */
    fun isTheServers(entry: ScheduleEntry, schedule: MedicationSchedule): Boolean =
        entry.unreadRule != null || (entry.cadence is Cadence.Rolling && schedule.entries.any { it.cadence !is Cadence.Rolling })

    private fun ScheduleEntry.hasATimeAt(slot: Instant, zone: ZoneId): Boolean =
        slot.atZone(zone).let { clock -> effectiveTimes.any { it.hour == clock.hour && it.minute == clock.minute } }

    /**
     * The medication names one next dose, whichever plan it is of. That of another plan hides the dose only the server
     * knows until the other one is answered, so the longer list of the server joins in.
     */
    private fun named(medication: Medication, named: List<NamedDoses>, now: Instant, clock: MedicationReminderClock, isCritical: Boolean): List<DoseAlarm> {
        val (unread, readable) = medication.schedule.entries.partition { isTheServers(it, medication.schedule) }
        if (unread.isEmpty()) return emptyList()
        val lastDay = medication.endsOn?.atZone(ZoneOffset.UTC)?.toLocalDate()
        return named.filter { it.medicationId == medication.id && it.schedule == medication.schedule }.flatMap { it.slots }.mapNotNull { slot ->
            val rings = clock.rings(slot)
            if (rings <= now) return@mapNotNull null
            if (lastDay != null && slot.atZone(clock.account).toLocalDate() > lastDay) return@mapNotNull null
            fun ScheduleEntry.hasIt() = hasATimeAt(slot, clock.account)
            // A plan the app can read rings by itself, by the clock of the phone.
            val entry = unread.firstOrNull { it.hasIt() } ?: unread.first().takeIf { readable.none { it.hasIt() } } ?: return@mapNotNull null
            DoseAlarm(
                medicationId = medication.id,
                occurrence = rings,
                ringsAt = rings,
                closesAt = rings.plusSeconds(MedicationRecurrenceEngine.graceSeconds(entry)),
                isCritical = isCritical,
                slot = slot,
            )
        }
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
        val ofTheMedication = MedicationRecurrenceEngine.Context(medication = medication, timeZone = clock.account, now = now)
        // The next dose of the server at a time only another entry has is the dose of that one.
        val isOfAnother = ofTheMedication.serverNextDueAt?.let { next -> !entry.hasATimeAt(next, clock.account) && medication.schedule.entries.any { it.hasATimeAt(next, clock.account) } } == true
        val context = if (isOfAnother) ofTheMedication.copy(serverNextDueAt = null) else ofTheMedication
        if (entry.unreadRule != null) {
            // The app reads "every third day" as "daily". Only the server knows the days: it names one dose, and with it the
            // day of every later time of this entry. That holds until it names another; the days between have none.
            val named = context.serverNextDueAt ?: return emptyList()
            val account = Calendar(clock.account)
            val ofTheDay = entry.effectiveTimes.map { account.dateBySettingTime(it.hour, it.minute, of = named) }
            val doses = if (named in ofTheDay) ofTheDay.filter { it >= named }.distinct().sorted() else listOf(named)
            val grace = MedicationRecurrenceEngine.graceSeconds(entry)
            return doses.mapNotNull { slot ->
                val rings = clock.rings(slot)
                if (rings <= now) return@mapNotNull null
                DoseAlarm(
                    medicationId = medication.id,
                    occurrence = rings,
                    ringsAt = rings,
                    closesAt = rings.plusSeconds(grace),
                    isCritical = isCritical,
                    slot = slot,
                )
            }.filterNot(isSettled)
        }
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
     * It goes on by the rule of the pages, so the phone rings on the day they name.
     */
    fun applyingOwnTakes(medications: List<Medication>, takes: List<ResolvedDose>, accountTimeZone: ZoneId, now: Instant): List<Medication> = medications.map { medication ->
        if (MedicationNextDose.countsFromTheLastDose(medication)) {
            return@map MedicationNextDose.settling(medication, takes.map(MedicationSettledDose::of), timeZone = accountTimeZone, now = now)
        }
        val last = takes.filter { it.medicationId == medication.id && it.wasTaken }.mapNotNull { it.takenAt }.maxOrNull() ?: return@map medication
        if (medication.lastTakenAt != null && medication.lastTakenAt >= last) medication else medication.copy(lastTakenAt = last)
    }
}
