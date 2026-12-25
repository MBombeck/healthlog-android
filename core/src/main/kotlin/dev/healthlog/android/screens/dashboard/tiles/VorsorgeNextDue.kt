package dev.healthlog.android.screens.dashboard.tiles

import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import java.time.Instant

/** Which preventive reminder the start page leads to, and which reading its button takes. Never works out a date itself. */
object VorsorgeNextDue {
    /** The soonest reminder that is on and has a date. */
    fun nextDue(from: List<MeasurementReminderRow>): MeasurementReminderRow? =
        from.filter { it.enabled }.mapNotNull { row -> row.nextDueAt?.let { it to row } }.minByOrNull { it.first }?.second

    /** The soonest one due now, today or before today on the day of the account. One that only comes up does not lead. */
    fun nextDueNow(from: List<MeasurementReminderRow>, now: Instant = HLClock.now(), calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)): MeasurementReminderRow? =
        nextDue(from.filter { row -> row.nextDueAt?.let { calendar.day(it) <= calendar.day(now) } == true })

    /**
     * The reminder a `checkup.view` leads to, null for the list. A booked visit
     * carries the same intent and is no reminder, so only `preventive_care` goes
     * straight to doing it; a kind of a later server opens the list too.
     */
    fun frontDoorReminder(
        forRailKind: String,
        reminders: List<MeasurementReminderRow>,
        now: Instant = HLClock.now(),
        calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone),
    ): MeasurementReminderRow? =
        if (forRailKind == DailyPriorityItem.Kind.preventiveCare.rawValue) nextDueNow(from = reminders, now = now, calendar = calendar) else null

    /** What the form of a reading can take for the server's type. Null for a text of one's own and for a type the form does not have. */
    fun prefillKind(forServerType: String?): MetricKind? = serverTypeToKind[forServerType]

    // The body mass index is missing: the form does not take one and would fall back to another kind.
    private val serverTypeToKind: Map<String, MetricKind> = mapOf(
        "WEIGHT" to MetricKind.weight,
        "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure,
        "PULSE" to MetricKind.pulse,
        "BLOOD_GLUCOSE" to MetricKind.glucose,
        "OXYGEN_SATURATION" to MetricKind.spo2,
        "BODY_TEMPERATURE" to MetricKind.bodyTemperature,
        "BODY_FAT" to MetricKind.bodyFat,
        "TOTAL_BODY_WATER" to MetricKind.bodyWater,
        "BONE_MASS" to MetricKind.boneMass,
        "WAIST_CIRCUMFERENCE" to MetricKind.waistCircumference,
    )
}
// inlined: VorsorgeCard.dueBucket: a day not after today is what `DueBucket.isDue` says
