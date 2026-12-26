package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.iso8601WithFractional

/**
 * What makes two lab values the same reading: one analyte on one day. A report
 * that was scanned once and is filed as a document later is known again on both ways.
 */
class LabReadingKey(
    /** The marker it goes to, null while only its name is known. */
    val markerId: String?,
    name: String,
    /** `YYYY-MM-DD` */
    val day: String,
) {
    /** Folded, see [LabScanStore.normalize]. */
    val name: String = LabScanStore.normalize(name)

    /** Two markers are told apart by their ids, whatever they are called. The name decides only where one side has no marker. */
    fun isSameReading(`as`: LabReadingKey): Boolean = when {
        day != `as`.day -> false
        markerId != null && `as`.markerId != null -> markerId == `as`.markerId
        else -> name.isNotEmpty() && name == `as`.name
    }

    companion object {
        /** A stored value, on the day the labs show it at. Null when it has none. */
        fun of(reading: LabResultDTO, calendar: Calendar = Calendar.current): LabReadingKey? {
            val moment = iso8601WithFractional(reading.takenAt)
            val date = when {
                moment == null || CalendarDate.isAnchor(moment) -> CalendarDate.localDay(reading.takenAt, calendar = calendar)
                else -> moment
            } ?: return null
            return LabReadingKey(markerId = reading.biomarkerId, name = reading.analyte, day = CalendarDate.key(forPicked = date, calendar = calendar))
        }
    }
}
