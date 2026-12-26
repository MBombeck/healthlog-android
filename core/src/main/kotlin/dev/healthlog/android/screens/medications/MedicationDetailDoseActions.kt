package dev.healthlog.android.screens.medications

import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseText
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.allowsManualDoseLogging
import dev.healthlog.android.models.countsAsActive
import dev.healthlog.android.models.plannedDose
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.services.MedicationServerResolvedSlots
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import dev.healthlog.android.widgetshared.MedicationDoseLook
import dev.healthlog.android.widgetshared.MedicationDosePhase
import dev.healthlog.android.widgetshared.MedicationDoseWords
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** The rules of the Today card on a medication's page. What it draws stands in the feature module, under the same name. */
object MedicationDetailDoseActions {
    /** Not without a plan, for a record, a mirrored one, one that is logged by itself, and a paused one. */
    fun offersActions(medication: Medication): Boolean =
        medication.countsAsActive && medication.tracksIntake && medication.allowsManualDoseLogging && !medication.asNeeded && medication.autoMarkTaken != true

    /** Today's doses in the order of their slots. */
    fun todayDoses(medicationId: String, todayIntakes: List<MedicationIntake>): List<MedicationIntake> =
        todayIntakes.filter { it.medicationId == medicationId }.sortedBy(::slot)

    /** The slot the server names, else the time the dose is planned for. */
    fun slot(of: MedicationIntake): Instant = of.doseState?.slotInstant ?: of.scheduledAt

    /**
     * The amount beside the time, null for none. A dose that is answered was as much as was written with it, whatever the
     * plan says. [isNamedAbove]: the head of the page names one amount for all, and only another one is said again.
     */
    fun amount(row: MedicationIntake, medication: Medication, isNamedAbove: Boolean, zone: ZoneId): String? {
        val isAnswered = row.status == IntakeStatus.taken || row.status == IntakeStatus.skipped
        val written = row.doseTaken?.trim()?.takeIf { it.isNotEmpty() && row.status == IntakeStatus.taken }
        if (written != null) return MedicationDoseText.shown(written).takeIf { !isNamedAbove || written != medication.dose.trim() }
        if (row.slotDose.isSaid && isAnswered) return null
        if (isNamedAbove && row.slotDose.dose?.run { differs || ambiguous } != true) return null
        return row.slotDose.or { medication.plannedDose(slot(row), zone) }.text.ifEmpty { null }
    }

    /** The word beside the time. A taken dose adds when it was taken. */
    fun stateText(`for`: MedicationIntake, look: MedicationDoseLook, zone: ZoneId = HLClock.zone()): String {
        val takenAt = `for`.takenAt
        val isTaken = look.phase == MedicationDosePhase.taken || look.phase == MedicationDosePhase.takenLate
        return if (isTaken && takenAt != null) "${look.title} ${HLTimeFormat.time(takenAt, UserDefaults.standard, zone)}" else look.title
    }

    /** What the card says while no dose waits: nothing planned today, or nothing left open. Null while a row still speaks for itself. */
    fun restingSentence(rows: List<MedicationIntake>, now: Instant): String? {
        if (rows.isEmpty()) return localized("med.detail.today.noneToday")
        val stillOpen = rows.any { row -> look(row, now).phase.let { it.isOpen && it != MedicationDosePhase.missed } }
        return if (stillOpen) null else localized("med.detail.today.nothingOpen")
    }

    /**
     * The dose the server names as the current one: today's open row of that
     * slot. A block without a target means there is none. An older server, and
     * the time before the block is read, leave it to [openDose].
     */
    fun currentOpenDose(
        medicationId: String,
        todayIntakes: List<MedicationIntake>,
        complianceDisplay: ComplianceDisplay?,
        now: Instant,
        /** What the card records or asks about. Past midnight the block may already speak of tonight. */
        tap: MedicationTapDose? = null,
        serverNamesDose: Boolean = MedicationCapabilities.isOpen(MedicationCapability.currentDoseOpenSlot, UserDefaults.standard),
    ): MedicationIntake? {
        tap?.named?.let { return it }
        if (!serverNamesDose || complianceDisplay == null) return openDose(medicationId, todayIntakes, now)
        val target = complianceDisplay.currentDose?.targetAt ?: return null
        val named = todayIntakes.filter { it.medicationId == medicationId && abs(slot(it).timeIntervalSince(target)) < 60 }
        // Taken or skipped since the block was read: the next open one.
        if (named.any { it.status == IntakeStatus.taken || it.status == IntakeStatus.skipped }) return openDose(medicationId, todayIntakes, now)
        return named.firstOrNull { it.status == IntakeStatus.pending || it.status == IntakeStatus.snoozed }
    }

    /** The dose the actions act on without a word of the server, see [MedicationTapDose]. A snoozed one is open: only its reminder moved. */
    fun openDose(medicationId: String, todayIntakes: List<MedicationIntake>, now: Instant): MedicationIntake? =
        MedicationTapDose.resolve(medicationId, todayIntakes, now).named

    /** The state the server resolved, else pending before the time and due after it. */
    fun look(`for`: MedicationIntake, now: Instant, serverState: Boolean = MedicationServerResolvedSlots.isAvailable()): MedicationDoseLook {
        if (serverState) {
            val resolved = `for`.doseState?.let { MedicationDoseLook.of(it.state, takenLate = it.takenLate) }
            if (resolved != null) return resolved
        }
        return MedicationDoseLook(
            when (`for`.status) {
                IntakeStatus.taken -> MedicationDosePhase.taken
                IntakeStatus.skipped -> MedicationDosePhase.skipped
                IntakeStatus.missed -> MedicationDosePhase.missed
                IntakeStatus.pending, IntakeStatus.snoozed, IntakeStatus.unknown ->
                    if (`for`.scheduledAt > now) MedicationDosePhase.pending else MedicationDosePhase.due
            },
        )
    }

    /** The line under the rows: the snooze, or that a missed dose still counts. */
    fun note(`for`: MedicationIntake, look: MedicationDoseLook, now: Instant, zone: ZoneId = HLClock.zone()): String? {
        val until = `for`.snoozedUntil
        if (`for`.status == IntakeStatus.snoozed && until != null && until > now) {
            return MedicationDoseWords.snoozedUntil(HLTimeFormat.time(until, UserDefaults.standard, zone))
        }
        return if (look.phase == MedicationDosePhase.missed) MedicationDoseWords.missedStillCounts else null
    }
}
