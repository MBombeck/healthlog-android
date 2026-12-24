package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.records.encode
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * A reminder of a check-up. When it is due is the server's word alone and never
 * worked out here. A matching reading settles it there by itself, so the app
 * says "done" only when the person does.
 */
@Serializable(with = MeasurementReminderRow.Serializer::class)
data class MeasurementReminderRow(
    val id: String,
    val label: String,
    /** The server's name of what settles it. Null for a text of one's own. */
    val measurementType: String?,
    /** Either this or [rrule]. */
    val intervalDays: Int?,
    val rrule: String?,
    val endsOn: Instant?,
    val origin: Origin,
    /** The hour of the day it rings at. */
    val notifyHour: Int?,
    val location: String?,
    val nextDueAt: Instant?,
    val lastSatisfiedAt: Instant?,
    val enabled: Boolean,
    /** From where the interval counts. */
    val anchorDate: Instant? = null,
    /** Put off while this lies ahead. */
    val snoozedUntil: Instant? = null,
    /** Skipping is no completion: later than [lastSatisfiedAt] means the last one was skipped. */
    val lastSkippedAt: Instant? = null,
    val skipCount: Int = 0,
) {
    enum class Origin(override val rawValue: String) : RawRepresentable {
        vorsorge("VORSORGE"),
        coach("COACH"),
        unknown("unknown"),
        ;

        companion object {
            fun of(wire: String?): Origin = entries.fromRawValue(wire) ?: unknown
        }
    }

    val isRRuleScheduled: Boolean
        get() = !rrule.isNullOrEmpty()

    internal object Serializer : HandWrittenCodable<MeasurementReminderRow>("MeasurementReminderRow") {
        override fun init(c: KeyedDecodingContainer) = MeasurementReminderRow(
            id = c.decode<String>("id"),
            label = c.decode<String>("label"),
            measurementType = c.decodeIfPresent<String>("measurementType"),
            intervalDays = c.decodeIfPresent<Int>("intervalDays"),
            rrule = c.decodeIfPresent<String>("rrule"),
            anchorDate = c.decodeDateIfPresent("anchorDate"),
            endsOn = c.decodeDateIfPresent("endsOn"),
            origin = Origin.of(wire = c.decodeIfPresent<String>("origin")),
            notifyHour = c.decodeIfPresent<Int>("notifyHour"),
            location = c.decodeIfPresent<String>("location"),
            nextDueAt = c.decodeDateIfPresent("nextDueAt"),
            lastSatisfiedAt = c.decodeDateIfPresent("lastSatisfiedAt"),
            snoozedUntil = c.decodeDateIfPresent("snoozedUntil"),
            lastSkippedAt = c.decodeDateIfPresent("lastSkippedAt"),
            skipCount = c.decodeIfPresent<Int>("skipCount") ?: 0,
            enabled = c.decodeIfPresent<Boolean>("enabled") ?: true,
        )

        /** Only for the app's own cache. */
        override fun encode(value: MeasurementReminderRow, c: KeyedEncodingContainer) {
            fun date(date: Instant?, key: String) = date?.let { c.encodeDate(it, key) }
            c.encode(value.id, "id")
            c.encode(value.label, "label")
            c.encodeIfPresent(value.measurementType, "measurementType")
            c.encodeIfPresent(value.intervalDays, "intervalDays")
            c.encodeIfPresent(value.rrule, "rrule")
            date(value.anchorDate, "anchorDate")
            date(value.endsOn, "endsOn")
            c.encode(value.origin.rawValue, "origin")
            c.encodeIfPresent(value.notifyHour, "notifyHour")
            c.encodeIfPresent(value.location, "location")
            date(value.nextDueAt, "nextDueAt")
            date(value.lastSatisfiedAt, "lastSatisfiedAt")
            date(value.snoozedUntil, "snoozedUntil")
            date(value.lastSkippedAt, "lastSkippedAt")
            c.encode(value.skipCount, "skipCount")
            c.encode(value.enabled, "enabled")
        }
    }

    companion object
}

/** One of the two families, never both. */
sealed interface ReminderCadence {
    data class Interval(val days: Int) : ReminderCadence
    data class Rrule(val rule: String) : ReminderCadence
}

// MARK: - Create / Update bodies

/** `POST /api/measurement-reminders`. What is missing takes the default of the server. */
@Serializable
data class MeasurementReminderCreate(
    val label: String,
    /** Null for a text of one's own. */
    val measurementType: String? = null,
    val intervalDays: Int? = null,
    val rrule: String? = null,
    val anchorDate: WireDate? = null,
    val notifyHour: Int? = null,
    val location: String? = null,
    val enabled: Boolean? = null,
) {
    constructor(
        label: String,
        measurementType: String?,
        cadence: ReminderCadence,
        anchorDate: Instant?,
        notifyHour: Int,
        location: String?,
        enabled: Boolean,
    ) : this(
        label = label,
        measurementType = measurementType,
        intervalDays = (cadence as? ReminderCadence.Interval)?.days,
        rrule = (cadence as? ReminderCadence.Rrule)?.rule,
        anchorDate = anchorDate,
        notifyHour = notifyHour,
        location = location?.trimmingWhitespacesAndNewlines()?.ifEmpty { null },
        enabled = enabled,
    )
}

/**
 * `PATCH /api/measurement-reminders/{id}`: only what changed. An older server
 * works the due day out anew with every PATCH, and a check-up that is overdue
 * would move on to next year because its name was corrected.
 */
@Serializable(with = MeasurementReminderUpdate.Serializer::class)
data class MeasurementReminderUpdate(
    val label: String? = null,
    val measurementType: RecordPatchField<String> = RecordPatchField.Unchanged,
    val intervalDays: RecordPatchField<Int> = RecordPatchField.Unchanged,
    val rrule: RecordPatchField<String> = RecordPatchField.Unchanged,
    val anchorDate: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    val notifyHour: Int? = null,
    val location: RecordPatchField<String> = RecordPatchField.Unchanged,
    val enabled: Boolean? = null,
) {
    /** Then nothing is sent. */
    val isEmpty: Boolean
        get() = this == MeasurementReminderUpdate()

    internal object Serializer : HandWrittenCodable<MeasurementReminderUpdate>("MeasurementReminderUpdate") {
        override fun init(c: KeyedDecodingContainer): MeasurementReminderUpdate =
            throw SerializationException("MeasurementReminderUpdate is only written")

        override fun encode(value: MeasurementReminderUpdate, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.label, "label")
            value.measurementType.encode(into = c, forKey = "measurementType")
            value.intervalDays.encode(into = c, forKey = "intervalDays")
            value.rrule.encode(into = c, forKey = "rrule")
            when (val anchor = value.anchorDate) {
                is RecordPatchField.Unchanged -> Unit
                is RecordPatchField.Clear -> c.encodeNil("anchorDate")
                is RecordPatchField.Set -> c.encodeDate(anchor.newValue, "anchorDate")
            }
            c.encodeIfPresent(value.notifyHour, "notifyHour")
            value.location.encode(into = c, forKey = "location")
            c.encodeIfPresent(value.enabled, "enabled")
        }
    }
}

// MARK: - Answers

/** Twice is as good as once: then [completed] is false, and the row is the server's all the same. */
@Serializable
data class MeasurementReminderCompletion(val completed: Boolean, val reminder: MeasurementReminderRow)

@Serializable
data class MeasurementReminderSkip(val skipped: Boolean, val reminder: MeasurementReminderRow)

/** A day and no moment: the server knows the hour. From tomorrow to five years ahead, anything else it refuses. */
@Serializable
data class MeasurementReminderSnooze(val until: String) {
    companion object {
        fun day(date: Instant, `in`: ZoneId): String = ProfileDay.key(date, `in`)
    }
}

@Serializable
data class MeasurementReminderSnoozeResult(val reminder: MeasurementReminderRow)

// omitted: Event: is MeasurementReminderEvent
