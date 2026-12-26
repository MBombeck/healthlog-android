package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDosePhaseTiming
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationRecurrenceEngine
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.MedicationWindowStatus
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.screens.shared.ClockTimeText
import dev.healthlog.android.services.MedicationServerResolvedSlots
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The rules of the section of active medications. What it draws stands in the feature module, under the same name. */
object ActiveMedicationsSection {
    enum class Content {
        cards,

        /** No active medication at all. */
        empty,

        /** Every active one is hidden; "Hidden" below carries them. */
        omitted,
    }

    fun content(visibleCount: Int, hiddenCount: Int): Content = when {
        visibleCount > 0 -> Content.cards
        hiddenCount > 0 -> Content.omitted
        else -> Content.empty
    }

    /**
     * The "last taken" of the card, the value the page of the medication shows:
     * the newest of its own `lastTakenAt` and what was taken today. The list is
     * only as fresh as its last read.
     */
    fun lastTakenAt(medication: Medication, todayIntakes: List<MedicationIntake>): Instant? {
        val latestTodayTake = todayIntakes
            .filter { it.medicationId == medication.id && it.status == IntakeStatus.taken }
            .mapNotNull { it.takenAt }
            .maxOrNull()
        return MedicationHeroSection.lastTaken(medication.lastTakenAt, latestHistoryTake = latestTodayTake)
    }

    /** The snooze that holds one of today's doses. */
    fun snoozedUntil(medicationId: String, todayIntakes: List<MedicationIntake>): Instant? = todayIntakes
        .filter { it.medicationId == medicationId && it.status == IntakeStatus.snoozed }
        .mapNotNull { it.snoozedUntil }
        .maxOrNull()

    /** Whether the server times an open dose of today, and what it says. */
    data class ServerWindow(val status: MedicationWindowStatus?)

    /**
     * The pill of the card from the server's instants. Null when no open row
     * carries them; a [ServerWindow] without a status when nothing is due yet.
     * Swift: a doubly optional `MedicationWindowStatus`.
     */
    fun serverWindowStatus(
        medicationId: String,
        todayIntakes: List<MedicationIntake>,
        now: Instant,
        enabled: Boolean = MedicationServerResolvedSlots.isAvailable(),
    ): ServerWindow? {
        if (!enabled) return null
        val phases = todayIntakes
            .filter { it.medicationId == medicationId && (it.status == IntakeStatus.pending || it.status == IntakeStatus.snoozed) }
            .mapNotNull { it.doseState?.phase(at = now) }
        if (phases.isEmpty()) return null
        return ServerWindow(
            when {
                MedicationDosePhaseTiming.missed in phases -> MedicationWindowStatus.veryLate
                MedicationDosePhaseTiming.overdue in phases -> MedicationWindowStatus.late
                MedicationDosePhaseTiming.due in phases -> MedicationWindowStatus.inWindow
                else -> null
            },
        )
    }

    /**
     * The open dose of today a tap on Taken or Skipped records: the latest that
     * is due already, else the next one. Never simply the earliest, or a tap in
     * the evening would record the morning.
     */
    fun resolveDispatchDose(medicationId: String, todayIntakes: List<MedicationIntake>, now: Instant): MedicationIntake? {
        val pending = todayIntakes.filter { it.medicationId == medicationId && it.status == IntakeStatus.pending }
        return pending.filter { it.scheduledAt <= now }.maxByOrNull { it.scheduledAt }
            ?: pending.minByOrNull { it.scheduledAt }
    }

    fun scheduleSummary(
        schedule: MedicationSchedule,
        locale: Locale = HLTimeFormat.current(UserDefaults.standard).formattingLocale,
    ): String = ClockTimeText.list(schedule.times, locale)

    // MARK: ActiveMedicationsSection+AdHocResolution.swift

    /**
     * What a tap on Taken or Skipped books when no open row of today is there:
     * today's slot by the rules of [MedicationTapDose]. One that is not due yet
     * the caller asks about. A day without a slot books [now], and the server
     * binds the dose by its time.
     *
     * [daySlots] are the open slots of today as the server counts them. Only
     * when that read failed does the device decide, and only for today.
     */
    fun resolveAdHocScheduledFor(
        medication: Medication,
        now: Instant,
        timeZone: ZoneId = HLClock.zone(),
        daySlots: List<IntakeSlotAttribution.DaySlot>? = null,
    ): Instant {
        // As needed: taking it is the slot.
        val entries = medication.schedule.entries
        if (entries.none { it.cadence != Cadence.AsNeeded }) return now
        if (daySlots != null) {
            val today = Calendar(timeZone).startOfDay(now)
            // Last evening's only while it can be taken.
            val slots = daySlots.filter { slot ->
                val row = MedicationIntake(id = "", medicationId = medication.id, scheduledAt = slot.instant, status = IntakeStatus.pending)
                slot.instant >= today || now <= MedicationTapDose.takeableUntil(row, medication, timeZone, now)
            }
            return IntakeSlotAttribution.meantSlot(now, slots, medication.createdAt)?.instant ?: now
        }
        val context = MedicationRecurrenceEngine.Context(medication, timeZone, now)
        return todaySlot(entries, context, now, timeZone) ?: now
    }

    /** Today's slot for such a tap. Null when there is none today. */
    fun todaySlot(entries: List<ScheduleEntry>, context: MedicationRecurrenceEngine.Context, now: Instant, timeZone: ZoneId): Instant? {
        val calendar = Calendar(timeZone)
        val startOfToday = calendar.startOfDay(now)
        val startOfTomorrow = calendar.dateByAddingDays(1, to = startOfToday)
        val today = entries.filter { it.cadence != Cadence.AsNeeded }.flatMap { entry ->
            MedicationRecurrenceEngine.occurrences(startOfToday..startOfTomorrow.minusSeconds(1), entry, context).map { it.at }
        }
        return MedicationTapDose.meant(today, now) { it }
    }
}
