package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.MeasurementReminderRow
import java.time.Instant

/** A check-up of one's own every 30 days, unless told otherwise. */
internal fun reminder(
    type: String? = null,
    label: String = "Reminder",
    origin: MeasurementReminderRow.Origin = MeasurementReminderRow.Origin.vorsorge,
    intervalDays: Int? = 30,
    rrule: String? = null,
    lastSatisfiedAt: Instant? = null,
    snoozedUntil: Instant? = null,
    lastSkippedAt: Instant? = null,
) = MeasurementReminderRow(
    id = "r1", label = label, measurementType = type, intervalDays = intervalDays, rrule = rrule, endsOn = null, origin = origin, notifyHour = 9,
    location = null, nextDueAt = null, lastSatisfiedAt = lastSatisfiedAt, enabled = true, snoozedUntil = snoozedUntil, lastSkippedAt = lastSkippedAt,
)
