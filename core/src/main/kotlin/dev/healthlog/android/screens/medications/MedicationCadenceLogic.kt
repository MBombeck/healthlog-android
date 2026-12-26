package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationDoseWindowDTO
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.RRULE
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.ScheduleType
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.util.Locale

/** The person's choice of units per slot, by `HH:mm`: not touched, "as the medication", or a number. */
typealias SlotDoseIntents = Map<String, RecordPatchField<Double>>

/** Between the picker and the server: the same rows as the web writes, and the same kind chosen when one is opened. */
object MedicationCadenceLogic {
    // MARK: Encode (kind + sub-controls to CadenceValue)

    fun encode(kind: CadenceKind, sub: CadenceSubControls, calendar: Calendar = Calendar.current): CadenceValue = when (kind) {
        CadenceKind.daily -> value(kind, rrule = "FREQ=DAILY")
        CadenceKind.weekdays -> value(kind, rrule = "FREQ=WEEKLY;BYDAY=${byDay(sub.weekdays.ifEmpty { setOf(Weekday.mon) })}")
        CadenceKind.everyNWeeks -> {
            val n = clamp(sub.intervalWeeks, 1, 52)
            value(kind, rrule = "FREQ=WEEKLY;INTERVAL=$n;BYDAY=${byDay(sub.weekdays.ifEmpty { setOf(Weekday.mon) })}")
        }
        CadenceKind.monthly -> value(kind, rrule = "FREQ=MONTHLY;BYMONTHDAY=${clamp(sub.dayOfMonth, 1, 31)}")
        CadenceKind.everyNMonths -> {
            val n = clamp(sub.intervalMonths, 1, 12)
            val d = clamp(sub.dayOfMonth, 1, 31)
            value(kind, rrule = "FREQ=MONTHLY;INTERVAL=$n;BYMONTHDAY=$d")
        }
        CadenceKind.yearly -> {
            val day = calendar.day(sub.yearlyDate)
            value(kind, rrule = "FREQ=YEARLY;BYMONTH=${day.monthValue};BYMONTHDAY=${day.dayOfMonth}")
        }
        CadenceKind.rolling -> value(kind, rollingIntervalDays = clamp(sub.rollingDays, 1, 365))
        CadenceKind.cyclic -> value(kind, cyclicOnWeeks = maxOf(1, sub.cyclicOnWeeks), cyclicOffWeeks = maxOf(0, sub.cyclicOffWeeks))
        CadenceKind.oneShot -> value(kind, oneShot = true)
        CadenceKind.asNeeded -> value(kind, asNeeded = true)
    }

    // MARK: Infer (existing medication to picker selection)

    data class Selection(val kind: CadenceKind, val sub: CadenceSubControls)

    /** Once and as needed are said by the medication and come before the rows: a medication as needed has none. */
    fun infer(from: Medication, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Selection {
        val sub = CadenceSubControls.makeDefault(now = now)
        if (from.oneShot) return Selection(CadenceKind.oneShot, sub)
        if (from.asNeeded) return Selection(CadenceKind.asNeeded, sub)
        val entry = from.schedule.entries.firstOrNull() ?: return Selection(CadenceKind.daily, sub)
        return inferFromCadence(entry.cadence, sub = sub, now = now, calendar = calendar)
    }

    /** The picker selection of one schedule row on its own. */
    fun infer(cadence: Cadence, now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Selection =
        inferFromCadence(cadence, sub = CadenceSubControls.makeDefault(now = now), now = now, calendar = calendar)

    /** The days of the week a picked rhythm can fall on. */
    fun weekdays(kind: CadenceKind, sub: CadenceSubControls): Set<Weekday> = when (kind) {
        CadenceKind.weekdays, CadenceKind.everyNWeeks -> sub.weekdays.ifEmpty { setOf(Weekday.mon) }
        else -> Weekday.entries.toSet()
    }

    private fun inferFromCadence(cadence: Cadence, sub: CadenceSubControls, now: Instant, calendar: Calendar): Selection = when (cadence) {
        is Cadence.Daily -> Selection(CadenceKind.daily, sub)
        is Cadence.Weekdays -> Selection(CadenceKind.weekdays, sub.copy(weekdays = cadence.days.ifEmpty { setOf(Weekday.mon) }))
        is Cadence.EveryNWeeks -> Selection(
            CadenceKind.everyNWeeks,
            sub.copy(intervalWeeks = clamp(cadence.interval, 1, 52), weekdays = cadence.days.ifEmpty { setOf(Weekday.mon) }),
        )
        is Cadence.Monthly -> Selection(CadenceKind.monthly, sub.copy(dayOfMonth = clamp(cadence.day, 1, 31)))
        is Cadence.EveryNMonths -> Selection(
            CadenceKind.everyNMonths,
            sub.copy(intervalMonths = clamp(cadence.interval, 1, 12), dayOfMonth = clamp(cadence.day, 1, 31)),
        )
        is Cadence.Yearly -> Selection(
            CadenceKind.yearly,
            sub.copy(yearlyDate = dateFrom(month = cadence.month, day = cadence.day, now = now, calendar = calendar)),
        )
        is Cadence.Rolling -> Selection(CadenceKind.rolling, sub.copy(rollingDays = clamp(cadence.intervalDays, 1, 365)))
        is Cadence.Cyclic -> Selection(
            CadenceKind.cyclic,
            sub.copy(cyclicOnWeeks = maxOf(1, cadence.weeksOn), cyclicOffWeeks = maxOf(0, cadence.weeksOff)),
        )
        is Cadence.OneShot -> Selection(CadenceKind.oneShot, sub)
        is Cadence.AsNeeded -> Selection(CadenceKind.asNeeded, sub)
        is Cadence.Legacy -> inferLegacy(days = cadence.days, intervalWeeks = cadence.intervalWeeks, sub = sub)
    }

    private fun inferLegacy(days: Set<Weekday>?, intervalWeeks: Int, sub: CadenceSubControls): Selection {
        val set = days.orEmpty()
        if (set.isEmpty() && intervalWeeks <= 1) return Selection(CadenceKind.daily, sub)
        if (intervalWeeks > 1) {
            return Selection(
                CadenceKind.everyNWeeks,
                sub.copy(intervalWeeks = clamp(intervalWeeks, 1, 52), weekdays = set.ifEmpty { setOf(Weekday.mon) }),
            )
        }
        return Selection(CadenceKind.weekdays, sub.copy(weekdays = set))
    }

    // MARK: Validation (mirror server cross-field invariants)

    /** What the server would refuse keeps Save closed. */
    fun isCadenceValid(value: CadenceValue, times: List<TimeOfDay>, startsOn: Instant?, endsOn: Instant?, graceMinutes: Int?): Boolean {
        if (value.rrule != null && value.rollingIntervalDays != null) return false

        if (startsOn != null && endsOn != null && endsOn < startsOn) return false

        return when (value.kind) {
            CadenceKind.oneShot -> startsOn != null && value.rrule == null && value.rollingIntervalDays == null
            CadenceKind.rolling -> times.size <= 1
            CadenceKind.asNeeded ->
                value.rrule == null && value.rollingIntervalDays == null && times.isEmpty() && graceMinutes == null
            CadenceKind.cyclic -> (value.cyclicOnWeeks ?: 0) >= 1 && (value.cyclicOffWeeks ?: -1) >= 0
            CadenceKind.daily, CadenceKind.weekdays, CadenceKind.everyNWeeks, CadenceKind.monthly,
            CadenceKind.everyNMonths, CadenceKind.yearly,
            -> times.isNotEmpty()
        }
    }

    data class CourseWindow(val startsOn: Instant?, val endsOn: Instant?)

    /** To "once" the end moves onto the start, which defaults to today. Away from it that end goes, or it would end the new course. */
    fun courseWindow(switchingFrom: CadenceKind, to: CadenceKind, startsOn: Instant?, endsOn: Instant?, today: Instant): CourseWindow {
        if (to == CadenceKind.oneShot) {
            val start = startsOn ?: today
            return CourseWindow(start, start)
        }
        if (switchingFrom == CadenceKind.oneShot) return CourseWindow(startsOn, null)
        return CourseWindow(startsOn, endsOn)
    }

    fun maxTimes(`for`: CadenceKind): Int = when (`for`) {
        CadenceKind.rolling -> 1
        CadenceKind.asNeeded -> 0
        CadenceKind.daily, CadenceKind.weekdays, CadenceKind.everyNWeeks, CadenceKind.monthly, CadenceKind.everyNMonths,
        CadenceKind.yearly, CadenceKind.cyclic, CadenceKind.oneShot,
        -> 8
    }

    // MARK: RMW: did the schedule change?

    /** Everything that shapes the rows. Without a change the write leaves `schedules` out and the server keeps its own. */
    data class ScheduleSnapshot(
        val cadenceKind: CadenceKind,
        val cadenceSub: CadenceSubControls,
        val times: List<TimeOfDay>,
        val startsOn: Instant?,
        val endsOn: Instant?,
        val isOneShot: Boolean,
        val graceMinutes: Int?,
        val slotUnitsPerDose: Map<String, Double> = emptyMap(),
    )

    fun scheduleDidChange(baseline: ScheduleSnapshot?, current: ScheduleSnapshot): Boolean = baseline != current

    // MARK: Build the wire DTO array

    private fun buildRows(
        value: CadenceValue,
        times: List<TimeOfDay>,
        graceMinutes: Int?,
        existingDoseWindows: List<MedicationDoseWindowDTO>?,
        slotUnitsPerDose: Map<String, Double>,
        slotEchoes: Map<String, MedicationScheduleRows.SlotEcho>,
    ): List<MedicationScheduleDTO> {
        val sortedTimes = times.sorted()
        val timeStrings = sortedTimes.map { MedicationFormLogic.formatTime(it) }
        val primary = sortedTimes.firstOrNull() ?: TimeOfDay(hour = 8, minute = 0)
        val windowStart = MedicationFormLogic.formatTime(primary)
        // A row that leaves the units out is created without them, so slots
        // that disagree become one row each.
        val groups = slotGroups(
            timeStrings.ifEmpty { listOf(windowStart) },
            slotUnitsPerDose = slotUnitsPerDose,
            slotEchoes = slotEchoes,
        )
        val rows = groups.map { group ->
            MedicationScheduleDTO(
                windowStart = group.times.firstOrNull() ?: windowStart,
                windowEnd = group.times.firstOrNull() ?: windowStart,
                unitsPerDose = group.unitsPerDose,
                timesOfDay = if (timeStrings.isEmpty()) null else group.times,
                reminderGraceMinutes = graceMinutes,
                doseWindows = windows(existingDoseWindows, group = group, surviving = timeStrings),
            )
        }

        return when (value.kind) {
            // No rows at all, and only together with the flag, see scheduleWrite.
            CadenceKind.asNeeded -> emptyList()
            CadenceKind.cyclic -> rows.map {
                it.copy(cyclicOnWeeks = value.cyclicOnWeeks, cyclicOffWeeks = value.cyclicOffWeeks, scheduleType = ScheduleType.cyclic)
            }
            CadenceKind.oneShot -> rows
            CadenceKind.rolling -> rows.map { it.copy(rollingIntervalDays = value.rollingIntervalDays) }
            CadenceKind.daily, CadenceKind.weekdays, CadenceKind.everyNWeeks, CadenceKind.monthly,
            CadenceKind.everyNMonths, CadenceKind.yearly,
            -> rows.map { it.copy(rrule = value.rrule) }
        }
    }

    data class ScheduleWrite(val schedules: List<MedicationScheduleDTO>, val asNeeded: Boolean)

    /** Rows and flag as one value: the server refuses rows with the flag, and no rows without it. */
    fun scheduleWrite(
        value: CadenceValue,
        times: List<TimeOfDay>,
        graceMinutes: Int?,
        existingDoseWindows: List<MedicationDoseWindowDTO>? = null,
        slotUnitsPerDose: Map<String, Double> = emptyMap(),
        slotEchoes: Map<String, MedicationScheduleRows.SlotEcho> = emptyMap(),
    ): ScheduleWrite = ScheduleWrite(
        schedules = buildSchedules(
            value = value,
            times = times,
            graceMinutes = graceMinutes,
            existingDoseWindows = existingDoseWindows,
            slotUnitsPerDose = slotUnitsPerDose,
            slotEchoes = slotEchoes,
        ),
        asNeeded = value.asNeeded,
    )

    private fun windows(existing: List<MedicationDoseWindowDTO>?, group: SlotGroup, surviving: List<String>): List<MedicationDoseWindowDTO>? =
        echoDoseWindows(existing, surviving = if (surviving.isEmpty()) emptyList() else group.times)

    /** The windows whose time is still there, each time once. Null when none is, so the key stays out. */
    fun echoDoseWindows(existing: List<MedicationDoseWindowDTO>?, surviving: List<String>): List<MedicationDoseWindowDTO>? =
        existing.orEmpty().filter { it.timeOfDay in surviving }.distinctBy { it.timeOfDay }.ifEmpty { null }

    /** `YYYY-MM-DD` of a course day held as midnight UTC. Read in UTC, so no zone moves it. */
    fun courseDay(anchor: Instant): String = isoDay(anchor, calendar = Calendar.utc)

    /** `YYYY-MM-DD` of the day the person picked, on the clock it was picked on. */
    fun isoDay(date: Instant, calendar: Calendar = Calendar.current): String {
        val day = calendar.day(date)
        return String.format(Locale.ROOT, "%04d-%02d-%02d", day.year, day.monthValue, day.dayOfMonth)
    }

    // MARK: Internal helpers

    private fun value(
        kind: CadenceKind,
        rrule: String? = null,
        rollingIntervalDays: Int? = null,
        oneShot: Boolean = false,
        asNeeded: Boolean = false,
        cyclicOnWeeks: Int? = null,
        cyclicOffWeeks: Int? = null,
    ) = CadenceValue(
        kind = kind,
        rrule = rrule,
        rollingIntervalDays = rollingIntervalDays,
        oneShot = oneShot,
        asNeeded = asNeeded,
        cyclicOnWeeks = cyclicOnWeeks,
        cyclicOffWeeks = cyclicOffWeeks,
    )

    /** Monday first. */
    private fun byDay(days: Set<Weekday>): String = RRULE.encodeByDay(days)

    private fun dateFrom(month: Int, day: Int, now: Instant, calendar: Calendar): Instant =
        calendar.date(year = calendar.day(now).year, month = clamp(month, 1, 12), day = clamp(day, 1, 31))

    private fun clamp(n: Int, lo: Int, hi: Int): Int = maxOf(lo, minOf(hi, n))

    // MARK: Per-slot raw inventory dose

    /** The rows of a save. Each carries the label and the dose of its time back, a replace would clear them. */
    fun buildSchedules(
        value: CadenceValue,
        times: List<TimeOfDay>,
        graceMinutes: Int?,
        existingDoseWindows: List<MedicationDoseWindowDTO>? = null,
        slotUnitsPerDose: Map<String, Double> = emptyMap(),
        slotEchoes: Map<String, MedicationScheduleRows.SlotEcho> = emptyMap(),
    ): List<MedicationScheduleDTO> {
        // Minutes that are set take the place of the window that said it so far.
        val echoes = if (graceMinutes == null) {
            slotEchoes
        } else {
            slotEchoes.mapValues { it.value.copy(window = null) }.filterValues { it.label != null || it.dose != null }
        }
        return buildRows(
            value = value,
            times = times,
            graceMinutes = graceMinutes,
            existingDoseWindows = existingDoseWindows,
            slotUnitsPerDose = slotUnitsPerDose,
            slotEchoes = echoes,
        ).map { it.echoing(echoes[it.windowStart]) }
    }

    /** The choices the server sent. A slot without one is absent: "as the medication" is not zero. */
    fun rawSlotUnitsPerDose(from: List<ScheduleEntry>): Map<String, Double> = unitsBySlot(from) { it.unitsPerDose }

    /** What each slot really takes. For showing, never for a write. */
    fun serverEffectiveUnitsPerDose(from: List<ScheduleEntry>): Map<String, Double> = unitsBySlot(from) { it.resolvedUnitsPerDose }

    private fun unitsBySlot(entries: List<ScheduleEntry>, units: (ScheduleEntry) -> Double?): Map<String, Double> {
        val map = mutableMapOf<String, Double>()
        for (entry in entries) {
            val value = units(entry) ?: continue
            for (time in entry.effectiveTimes) map[MedicationFormLogic.formatTime(time)] = value
        }
        return map
    }

    fun resolveSlotUnitsPerDose(existing: Map<String, Double>, intents: SlotDoseIntents): Map<String, Double> {
        val resolved = existing.toMutableMap()
        for ((time, intent) in intents) {
            when (intent) {
                is RecordPatchField.Unchanged -> continue
                is RecordPatchField.Clear -> resolved.remove(time)
                is RecordPatchField.Set -> resolved[time] = intent.newValue
            }
        }
        return resolved
    }

    data class SlotGroup(val times: List<String>, val unitsPerDose: Double?)

    /** One row for all times as long as they agree on units, label and dose; else one row each. A window that counts belongs to one time. */
    fun slotGroups(
        times: List<String>,
        slotUnitsPerDose: Map<String, Double>,
        slotEchoes: Map<String, MedicationScheduleRows.SlotEcho> = emptyMap(),
    ): List<SlotGroup> {
        val first = times.firstOrNull() ?: return listOf(SlotGroup(times = emptyList(), unitsPerDose = null))
        val shared = slotUnitsPerDose[first]
        val sharedEcho = slotEchoes[first]
        val isAlone = times.size == 1 || sharedEcho?.window == null
        if (isAlone && times.all { slotUnitsPerDose[it] == shared && slotEchoes[it] == sharedEcho }) {
            return listOf(SlotGroup(times = times, unitsPerDose = shared))
        }
        return times.map { SlotGroup(times = listOf(it), unitsPerDose = slotUnitsPerDose[it]) }
    }
}
