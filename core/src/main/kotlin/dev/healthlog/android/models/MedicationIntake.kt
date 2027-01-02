package dev.healthlog.android.models

import dev.healthlog.android.repositories.IntakeAnsweredSlot
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.PlannedTime
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.tryOrNull
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable

/** One row of today's list. */
@Serializable(with = MedicationIntake.Serializer::class)
data class MedicationIntake(
    val id: String,
    val medicationId: String,
    val scheduledAt: Instant,
    val takenAt: Instant? = null,
    val status: IntakeStatus,
    /** For this slot alone, not for the medication. */
    val snoozedUntil: Instant? = null,
    /** Who recorded it, see [dev.healthlog.android.widgetshared.MedicationTakenVia]. */
    val takenVia: String? = null,
    /** An undo sends it back, so it never removes a dose someone recorded since. */
    val syncVersion: Int? = null,
    val idempotencyKey: String? = null,
    /** The state the server resolved, null from an older one. */
    val doseState: ServerDoseState? = null,
    /** How much it is, as long as it is open. */
    val slotDose: SlotDoseAnswer = SlotDoseAnswer.unsaid,
    /** What was written with the dose. Null: nothing was, and nobody knows how much it was. */
    val doseTaken: String? = null,
) {
    /**
     * A new field that is missing or of another type is null and never costs
     * the row. The dose state comes flat on the row and is nested in the cache.
     *
     * An extra dose stands at the minute it was taken, also at the second 02:30:
     * read as the first it would answer the dose planned there. A skip on no slot
     * is read as planned, for that is how 1.50 lists the skip of a planned dose.
     */
    internal object Serializer : HandWrittenCodable<MedicationIntake>("MedicationIntake") {
        override fun init(c: KeyedDecodingContainer): MedicationIntake {
            val state = tryOrNull { c.decodeIfPresent<String>("state") }
            val cached = if (state == null) tryOrNull { c.decodeIfPresent<ServerDoseState>("doseState") } else null
            val slot = if (state != null) tryOrNull { c.decodeDateIfPresent("slotInstant") } else cached?.slotInstant
            val named = c.decodeDate("scheduledAt")
            val takenAt = c.decodeDateIfPresent("takenAt")
            val isExtra = (state != null || cached != null) && slot == null && takenAt == named
            val scheduledAt = if (isExtra) named else PlannedTime.read(named)
            // The window moves with the slot it belongs to.
            val moved = Duration.between(named, scheduledAt)
            return MedicationIntake(
                id = c.decode<String>("id"),
                medicationId = c.decode<String>("medicationId"),
                scheduledAt = scheduledAt,
                takenAt = takenAt,
                status = c.decode<IntakeStatus>("status"),
                snoozedUntil = c.decodeDateIfPresent("snoozedUntil"),
                takenVia = tryOrNull { c.decodeIfPresent<String>("takenVia") },
                syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
                idempotencyKey = tryOrNull { c.decodeIfPresent<String>("idempotencyKey") },
                doseState = if (state != null) {
                    ServerDoseState(
                        state = state,
                        takenLate = tryOrNull { c.decodeIfPresent<Boolean>("takenLate") } == true,
                        dueAt = tryOrNull { c.decodeDateIfPresent("dueAt") }?.plus(moved),
                        overdueSince = tryOrNull { c.decodeDateIfPresent("overdueSince") }?.plus(moved),
                        slotInstant = slot?.let { PlannedTime.read(it) },
                        missedAfter = tryOrNull { c.decodeDateIfPresent("missedAfter") }?.plus(moved),
                    )
                } else {
                    cached
                },
                slotDose = SlotDoseAnswer.read(c, "slotDose"),
                doseTaken = tryOrNull { c.decodeIfPresent<String>("doseTaken") },
            )
        }

        override fun encode(value: MedicationIntake, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.medicationId, "medicationId")
            c.encodeDate(value.scheduledAt, "scheduledAt")
            value.takenAt?.let { c.encodeDate(it, "takenAt") }
            c.encode(value.status, "status")
            value.snoozedUntil?.let { c.encodeDate(it, "snoozedUntil") }
            c.encodeIfPresent(value.takenVia, "takenVia")
            c.encodeIfPresent(value.syncVersion, "syncVersion")
            c.encodeIfPresent(value.idempotencyKey, "idempotencyKey")
            c.encodeIfPresent(value.doseState, "doseState")
            value.slotDose.write(c, "slotDose")
            c.encodeIfPresent(value.doseTaken, "doseTaken")
        }
    }

    companion object {
        /**
         * In the night a time comes twice a server that was updated between the two may name both, see [PlannedTime]. That
         * is one dose: the row that holds an answer stays, of two open ones the first.
         */
        fun oncePerSlot(rows: List<MedicationIntake>): List<MedicationIntake> {
            fun answered(row: MedicationIntake) = row.status == IntakeStatus.taken || row.status == IntakeStatus.skipped
            return rows.filterIndexed { index, row ->
                answered(row) || !PlannedTime.comesTwice(row.scheduledAt) || rows.withIndex().none { (at, other) ->
                    other.medicationId == row.medicationId && other.scheduledAt == row.scheduledAt && !other.namesNoSlot &&
                        (answered(other) || at < index)
                }
            }
        }
    }
}

/** What the server says about one slot, thresholds included. The app never grades "overdue" by its own. */
@Serializable
data class ServerDoseState(
    /** `upcoming`, `due`, `overdue`, `taken`, `skipped`, `missed`, or a word nothing is derived from. */
    val state: String,
    @Required val takenLate: Boolean = false,
    /** The window opens. */
    val dueAt: WireDate? = null,
    val overdueSince: WireDate? = null,
    val slotInstant: WireDate? = null,
    /** From here on it counts as missed. */
    val missedAfter: WireDate? = null,
) {
    /** Where the dose stands at [now], by the server's three moments. Null when it sent none. */
    fun phase(at: Instant): MedicationDosePhaseTiming? {
        if (dueAt == null && overdueSince == null && missedAfter == null) return null
        if (missedAfter != null && at >= missedAfter) return MedicationDosePhaseTiming.missed
        if (overdueSince != null && at >= overdueSince) return MedicationDosePhaseTiming.overdue
        if (dueAt != null && at >= dueAt) return MedicationDosePhaseTiming.due
        return MedicationDosePhaseTiming.pending
    }

    val isOverdue: Boolean
        get() = state == "overdue"
}

/** The bare row an intake write answers with. Its time is called `scheduledFor`, and it has no `status`. */
@Serializable(with = MedicationIntakeWireDTO.Serializer::class)
data class MedicationIntakeWireDTO(
    val id: String,
    val medicationId: String,
    val scheduledFor: Instant,
    val takenAt: Instant? = null,
    val skipped: Boolean = false,
    val snoozedUntil: Instant? = null,
    val takenVia: String? = null,
    val syncVersion: Int? = null,
    val idempotencyKey: String? = null,
    /** The slot was taken before; nothing was written, the row is the first dose. */
    val alreadyTaken: Boolean = false,
    /** The slot the row is on. Not [scheduledFor], which for a dose outside the plan is the time it was taken. */
    val slot: IntakeAnsweredSlot = IntakeAnsweredSlot.Unstated,
) {
    internal object Serializer : HandWrittenCodable<MedicationIntakeWireDTO>("MedicationIntakeWireDTO") {
        override fun init(c: KeyedDecodingContainer): MedicationIntakeWireDTO {
            val slot = IntakeAnsweredSlot.decode(from = c, forKey = "slotInstant")
            val named = c.decodeDate("scheduledFor")
            val takenAt = c.decodeDateIfPresent("takenAt")
            return MedicationIntakeWireDTO(
                id = c.decode<String>("id"),
                medicationId = c.decode<String>("medicationId"),
                scheduledFor = if (slot.isExtraDose && takenAt == named) named else PlannedTime.read(named),
                takenAt = takenAt,
                skipped = c.decodeIfPresent<Boolean>("skipped") ?: false,
                snoozedUntil = c.decodeDateIfPresent("snoozedUntil"),
                takenVia = tryOrNull { c.decodeIfPresent<String>("takenVia") },
                syncVersion = tryOrNull { c.decodeIfPresent<Int>("syncVersion") },
                idempotencyKey = tryOrNull { c.decodeIfPresent<String>("idempotencyKey") },
                alreadyTaken = tryOrNull { c.decodeIfPresent<Boolean>("alreadyTaken") } == true,
                slot = slot,
            )
        }

        override fun encode(value: MedicationIntakeWireDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.medicationId, "medicationId")
            c.encodeDate(value.scheduledFor, "scheduledFor")
            value.takenAt?.let { c.encodeDate(it, "takenAt") }
            c.encode(value.skipped, "skipped")
            value.snoozedUntil?.let { c.encodeDate(it, "snoozedUntil") }
            c.encodeIfPresent(value.takenVia, "takenVia")
            c.encodeIfPresent(value.syncVersion, "syncVersion")
            c.encodeIfPresent(value.idempotencyKey, "idempotencyKey")
            if (value.alreadyTaken) c.encode(true, "alreadyTaken")
            when (value.slot) {
                is IntakeAnsweredSlot.Unstated -> Unit
                is IntakeAnsweredSlot.NoSlot -> c.encodeNil("slotInstant")
                is IntakeAnsweredSlot.Slot -> c.encodeDate(value.slot.instant, "slotInstant")
            }
        }
    }

    val alreadyTakenError: MedicationAlreadyTaken?
        get() = if (alreadyTaken) MedicationAlreadyTaken(takenAt = takenAt, source = takenVia, slot = slot) else null

    /** The state as the today route would name it. */
    fun toDomain(now: Instant = HLClock.now()): MedicationIntake {
        val status = if (skipped) {
            IntakeStatus.skipped
        } else if (takenAt != null) {
            IntakeStatus.taken
        } else if (snoozedUntil != null && snoozedUntil > now) {
            IntakeStatus.snoozed
        } else {
            IntakeStatus.pending
        }
        return MedicationIntake(
            id = id,
            medicationId = medicationId,
            scheduledAt = scheduledFor,
            takenAt = takenAt,
            status = status,
            snoozedUntil = snoozedUntil,
            takenVia = takenVia,
            syncVersion = syncVersion,
            idempotencyKey = idempotencyKey,
        )
    }
}

@Serializable(with = IntakeStatusSerializer::class)
enum class IntakeStatus(override val rawValue: String) : RawRepresentable {
    pending("pending"),
    taken("taken"),
    skipped("skipped"),
    snoozed("snoozed"),
    missed("missed"),

    /** A word this app does not know. Never taken, never sent, never counted. */
    unknown("__UNKNOWN__"),
    ;

    companion object
}

/** Where an open dose stands on the server's clock. */
enum class MedicationDosePhaseTiming { pending, due, overdue, missed }

// omitted: withoutVersion: a data class has `copy`
