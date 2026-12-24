package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId

/**
 * What the form changed about [for]. Of the two families of a cadence only the
 * one that was chosen is sent: the server clears the other. A rule that differs
 * in case or spaces only is the same rule.
 */
fun MeasurementReminderRow.Companion.editingPatch(
    `for`: MeasurementReminderRow,
    label: String,
    measurementType: String?,
    cadence: ReminderCadence,
    anchorDate: Instant?,
    notifyHour: Int,
    location: String?,
    enabled: Boolean,
    timeZone: ZoneId = ProfileDay.timeZone,
): MeasurementReminderUpdate {
    val row = `for`
    val keepsInterval = cadence !is ReminderCadence.Interval || (!row.isRRuleScheduled && row.intervalDays == cadence.days)
    val keepsRule = cadence !is ReminderCadence.Rrule || (row.isRRuleScheduled && normalisedRule(row.rrule) == normalisedRule(cadence.rule))
    return MeasurementReminderUpdate(
        label = label.takeIf { it != row.label },
        measurementType = field(new = measurementType?.ifEmpty { null }, stored = row.measurementType),
        intervalDays = if (keepsInterval) RecordPatchField.Unchanged else RecordPatchField.Set((cadence as ReminderCadence.Interval).days),
        rrule = if (keepsRule) RecordPatchField.Unchanged else RecordPatchField.Set((cadence as ReminderCadence.Rrule).rule),
        anchorDate = anchorField(new = anchorDate, stored = row.anchorDate, timeZone = timeZone),
        notifyHour = notifyHour.takeIf { it != row.notifyHour },
        location = field(new = location?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }, stored = row.location),
        enabled = enabled.takeIf { it != row.enabled },
    )
}

private fun field(new: String?, stored: String?): RecordPatchField<String> = when {
    new == stored -> RecordPatchField.Unchanged
    new != null -> RecordPatchField.Set(new)
    else -> RecordPatchField.Clear
}

/** The same day of the account is the same anchor. The server compares it so. */
private fun anchorField(new: Instant?, stored: Instant?, timeZone: ZoneId): RecordPatchField<Instant> = when {
    new == null -> if (stored == null) RecordPatchField.Unchanged else RecordPatchField.Clear
    stored != null && ProfileDay.key(new, timeZone) == ProfileDay.key(stored, timeZone) -> RecordPatchField.Unchanged
    else -> RecordPatchField.Set(new)
}

private fun normalisedRule(rule: String?): String = rule.orEmpty().uppercase().replace(" ", "")
// inlined: clearableField: `field`
