package dev.healthlog.android.repositories

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationPlanHistory
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.MedicationScheduleRecurrence
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.ScheduleType
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable

/**
 * **The rows of a medication's schedule as the server stores them.**
 *
 * `PUT /api/medications/{id}` replaces every row, and the app's own model of a
 * row keeps less than the server does: a rule such as `BYMONTHDAY=1,15` reads as
 * "the 1st". A plan with several rhythms is therefore edited on the rows
 * themselves: the changed one is written anew, every other one goes back exactly
 * as it came.
 */
data class MedicationPlanRows(
    val medicationID: String,
    val rows: List<MedicationScheduleDTO>,
    /** Doses are not tracked: the rows are kept for information, and the server takes new ones only from a write that names `trackIntake`. */
    val isRecord: Boolean,
) {
    /** Every row can be sent back as it is. A row of a type this app cannot name could not, so such a plan stays read-only. */
    val canBeReplaced: Boolean
        get() = rows.isNotEmpty() && rows.all { it.scheduleType != ScheduleType.unknown }

    companion object {
        fun of(wire: MedicationWireDTO): MedicationPlanRows {
            val isRecord = wire.trackIntake == false
            return MedicationPlanRows(medicationID = wire.id, rows = (if (isRecord) wire.recordedSchedules else wire.schedules).orEmpty(), isRecord = isRecord)
        }
    }
}

/**
 * One row of the write that replaces them. The read names the old filter of
 * weekdays as text (`"i2;1,3"`), the write takes it as numbers and an interval,
 * so a row read is not a row to send.
 */
@Serializable(with = MedicationPlanRowInput.Serializer::class)
data class MedicationPlanRowInput(val row: MedicationScheduleDTO) {
    internal object Serializer : HandWrittenCodable<MedicationPlanRowInput>("MedicationPlanRowInput") {
        override fun init(c: KeyedDecodingContainer): MedicationPlanRowInput = error("only sent")

        override fun encode(value: MedicationPlanRowInput, c: KeyedEncodingContainer) {
            val row = value.row
            c.encode(row.windowStart, "windowStart")
            c.encode(row.windowEnd ?: row.windowStart, "windowEnd")
            c.encodeIfPresent(row.label, "label")
            c.encodeIfPresent(row.dose, "dose")
            c.encodeIfPresent(row.unitsPerDose, "unitsPerDose")
            val stored = row.daysOfWeek
            if (!stored.isNullOrEmpty()) {
                val recurrence = MedicationScheduleRecurrence.parse(stored)
                c.encode(recurrence.daysOfWeek, "daysOfWeek")
                c.encode(recurrence.intervalWeeks, "intervalWeeks")
            }
            c.encodeIfPresent(row.timesOfDay, "timesOfDay")
            c.encodeIfPresent(row.rrule, "rrule")
            c.encodeIfPresent(row.rollingIntervalDays, "rollingIntervalDays")
            c.encodeIfPresent(row.reminderGraceMinutes, "reminderGraceMinutes")
            c.encodeIfPresent(row.scheduleType, "scheduleType")
            c.encodeIfPresent(row.cyclicOnWeeks, "cyclicOnWeeks")
            c.encodeIfPresent(row.cyclicOffWeeks, "cyclicOffWeeks")
            c.encodeIfPresent(row.doseWindows, "doseWindows")
        }
    }
}

/** The rows, and `trackIntake: false` for a record: where it is not named, the server keeps the old rows. */
@Serializable
data class MedicationPlanReplaceBody(val schedules: List<MedicationPlanRowInput>, val trackIntake: Boolean? = null) {
    companion object {
        fun of(plan: MedicationPlanRows) =
            MedicationPlanReplaceBody(schedules = plan.rows.map(::MedicationPlanRowInput), trackIntake = if (plan.isRecord) false else null)
    }
}

// Both calls are made while the person waits and never stand in the queue: a
// replace sent later would write the rows of an older day over a plan that has
// changed meanwhile.

suspend fun MedicationsRepository.planRows(id: String): MedicationPlanRows =
    MedicationPlanRows.of(api.send(APIRequest.get<MedicationWireDTO>("/api/medications/$id")))

/** Replaces the plan and answers with the medication as it is now and its rows. The server closes the plan so far as an entry of the history. */
suspend fun MedicationsRepository.replacePlan(plan: MedicationPlanRows): Pair<Medication, MedicationPlanRows> {
    val wire = api.send(
        APIRequest.put<MedicationWireDTO, _>("/api/medications/${plan.medicationID}", MedicationPlanReplaceBody.of(plan), idempotencyKey = IdempotencyKey()),
    )
    return wire.toDomain() to MedicationPlanRows.of(wire)
}

/** The closed plans of a medication. */
suspend fun MedicationsRepository.planHistory(id: String): MedicationPlanHistory =
    api.send(APIRequest.get<MedicationPlanHistory>("/api/medications/$id/schedule-revisions"))
