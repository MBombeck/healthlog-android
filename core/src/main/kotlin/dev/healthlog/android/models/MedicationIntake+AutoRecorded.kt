package dev.healthlog.android.models

/** A dose the server recorded by itself. It counts like any other, only the history says so. */
val MedicationDoseHistoryRow.Intake.isAutoRecordedTake: Boolean
    get() = autoRecorded == true && !skipped && takenAt != null

val PaginatedIntakeEvent.isAutoRecordedTake: Boolean
    get() = autoRecorded == true && !skipped && takenAt != null
