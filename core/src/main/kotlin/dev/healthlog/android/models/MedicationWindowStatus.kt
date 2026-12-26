package dev.healthlog.android.models

import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Whether a dose is due now or overdue and not taken yet. The engine and the
 * server's next dose only look ahead, so the card asks here. For showing only:
 * no reminder is planned from it.
 */
enum class MedicationWindowStatus {
    /** Inside the window: "due now". */
    inWindow,

    /** Up to [defaultLateMinutes] after its end. */
    late,

    /** Later than that, up to [defaultMissedMinutes]. */
    veryLate,
    ;

    internal data class DoseBand(val timeOfDay: TimeOfDay, val startMinutes: Int, val endMinutes: Int)

    internal data class ResolvedStatus(val status: MedicationWindowStatus, val band: DoseBand, val allBands: List<DoseBand>)

    companion object {
        /** While the thresholds of the server are not known. */
        val defaultLateMinutes: Int
            get() = MedicationReminderThresholds.standard.lateMinutes
        val defaultMissedMinutes: Int
            get() = MedicationReminderThresholds.standard.missedMinutes
        internal const val defaultOnTimeHalfWidthMinutes = 60
        internal const val defaultEarlyGraceMinutes = 60

        /** The most pressing state over all rows, in the order in window, late, very late. Null when nothing is open. */
        fun reduce(
            medication: Medication,
            now: Instant = HLClock.now(),
            timeZone: ZoneId = HLClock.zone(),
            thresholds: MedicationReminderThresholds = MedicationReminderThresholds.current,
        ): MedicationWindowStatus? = reduce(medication, now, timeZone, lateMinutes = thresholds.lateMinutes, missedMinutes = thresholds.missedMinutes)

        /** The same with the two thresholds spelled out. */
        fun reduce(
            medication: Medication,
            now: Instant = HLClock.now(),
            timeZone: ZoneId = HLClock.zone(),
            lateMinutes: Int,
            missedMinutes: Int,
        ): MedicationWindowStatus? {
            if (!medication.countsAsActive) return null

            val calendar = Calendar(timeZone)

            val entries = medication.schedule.entries
            if (entries.isEmpty()) return null

            val yesterday = calendar.dateByAddingDays(-1, to = now)
            fun isDoseDay(entry: ScheduleEntry, day: Instant) =
                firesToday(entry, now = day, calendar = calendar) && hasDose(on = day, entry, medication, calendar, timeZone, now)
            val passedDoseCount = countPassedSchedules(entries = entries.filter { isDoseDay(it, now) }, now = now, calendar = calendar)
            val todayEventCount = medication.todayEventCount ?: 0
            val hasUncoveredOverdue = todayEventCount < passedDoseCount

            // The server's next dose lies ahead and none is open: the clock
            // alone must not call anything due before its window opens.
            val serverUpcomingDue = medication.nextDueAt?.takeIf { !medication.hasOpenOverdueDose && it > now }

            var best: MedicationWindowStatus? = null
            for (entry in entries) {
                // After midnight yesterday's window may still be open, so the
                // weekday is asked for both days.
                val entryFiresToday = isDoseDay(entry, now)
                val entryFiredYesterday = isDoseDay(entry, yesterday)
                if (!entryFiresToday && !entryFiredYesterday) continue
                val resolved = resolvedWindowStatus(
                    entry = entry,
                    now = now,
                    calendar = calendar,
                    lateMinutes = lateMinutes,
                    missedMinutes = missedMinutes,
                    firesToday = entryFiresToday,
                    firedYesterday = entryFiredYesterday,
                ) ?: continue
                if (!isOwed(entry = entry, band = resolved.band, createdAt = medication.createdAt, now = now, calendar = calendar)) continue
                val status = resolved.status

                // Overdue belongs to the server here. A plan of every seven
                // days would otherwise be late on the six days in between.
                if (serverUpcomingDue != null) {
                    if (status != inWindow || !calendar.isDate(serverUpcomingDue, inSameDayAs = now)) continue
                }

                // Every dose that has passed is covered by one of today's.
                if (status != inWindow && !hasUncoveredOverdue) continue

                // Already taken in this window.
                if (status == inWindow && isLastIntakeInBand(
                        lastTakenAt = medication.lastTakenAt,
                        band = resolved.band,
                        allBands = resolved.allBands,
                        now = now,
                        calendar = calendar,
                    )
                ) {
                    continue
                }

                val current = best
                if (current == null || priority(status) > priority(current)) best = status
            }
            return best
        }

        // MARK: #191 not-owed doses

        /**
         * A dose whose time had passed when the medication was created is
         * neither due nor late nor missed. A rolling plan counts from its
         * doses and is exempt.
         */
        internal fun isOwed(entry: ScheduleEntry, band: DoseBand, createdAt: Instant?, now: Instant, calendar: Calendar): Boolean {
            if (entry.cadence is Cadence.Rolling) return true
            if (createdAt == null) return true
            val slot = calendar.dateBySettingTime(hour = band.timeOfDay.hour, minute = band.timeOfDay.minute, of = now)
            // Later today it is the next dose.
            if (slot > now) return true
            return slot >= createdAt
        }

        // MARK: v1.16.4 server overdue-flag fallback

        /**
         * The server's own "overdue", for plans whose open dose lies days
         * back. Never [veryLate], the server does not say how late. Callers
         * ask [reduce] first.
         */
        fun serverOverdueFallback(medication: Medication, now: Instant = HLClock.now()): MedicationWindowStatus? {
            if (!medication.countsAsActive || !medication.hasOpenOverdueDose) return null
            val due = medication.nextDueAt ?: return null
            return if (due <= now) late else null
        }

        // MARK: Per-entry window status (mirrors `getWindowStatus`)

        internal fun windowStatus(
            entry: ScheduleEntry,
            now: Instant,
            calendar: Calendar,
            lateMinutes: Int,
            missedMinutes: Int,
            firesToday: Boolean = true,
            firedYesterday: Boolean = true,
        ): MedicationWindowStatus? = resolvedWindowStatus(
            entry = entry,
            now = now,
            calendar = calendar,
            lateMinutes = lateMinutes,
            missedMinutes = missedMinutes,
            firesToday = firesToday,
            firedYesterday = firedYesterday,
        )?.status

        internal fun resolvedWindowStatus(
            entry: ScheduleEntry,
            now: Instant,
            calendar: Calendar,
            lateMinutes: Int,
            missedMinutes: Int,
            firesToday: Boolean,
            firedYesterday: Boolean,
        ): ResolvedStatus? {
            val nowMins = minutesOfDay(now, calendar = calendar)
            val bands = resolveDoseBands(entry)
            var best: ResolvedStatus? = null
            for (band in bands) {
                val inYesterdayTail = nowMins < band.startMinutes && band.endMinutes > 24 * 60
                if (!(if (inYesterdayTail) firedYesterday else firesToday)) continue
                val adjustedNow = if (inYesterdayTail) nowMins + 24 * 60 else nowMins
                val minutesPastEnd = adjustedNow - band.endMinutes
                val status = if (adjustedNow >= band.startMinutes && adjustedNow <= band.endMinutes) {
                    inWindow
                } else if (minutesPastEnd > 0 && minutesPastEnd <= lateMinutes) {
                    late
                } else if (minutesPastEnd > lateMinutes && minutesPastEnd <= missedMinutes) {
                    veryLate
                } else {
                    continue
                }
                val candidate = ResolvedStatus(status = status, band = band, allBands = bands)
                val current = best
                if (current == null || priority(status) > priority(current.status)) best = candidate
            }
            return best
        }

        // MARK: Intake coverage

        internal fun isLastIntakeInBand(
            lastTakenAt: Instant?,
            band: DoseBand,
            allBands: List<DoseBand>,
            now: Instant,
            calendar: Calendar,
        ): Boolean {
            if (lastTakenAt == null || !calendar.isDate(lastTakenAt, inSameDayAs = now)) return false
            val intakeMinutes = minutesOfDay(lastTakenAt, calendar = calendar)
            val adjustedIntake =
                if (intakeMinutes < band.startMinutes && band.endMinutes > 24 * 60) intakeMinutes + 24 * 60 else intakeMinutes
            val previousBandFloor = allBands.map { it.endMinutes }.filter { it <= band.startMinutes }.maxOrNull() ?: 0
            val startWithGrace = maxOf(band.startMinutes - defaultEarlyGraceMinutes, previousBandFloor, 0)
            return adjustedIntake >= startWithGrace && adjustedIntake <= band.endMinutes
        }

        // MARK: Passed-schedule count (mirrors `countPassedSchedules`)

        internal fun countPassedSchedules(entries: List<ScheduleEntry>, now: Instant, calendar: Calendar): Int {
            val nowMins = minutesOfDay(now, calendar = calendar)
            return entries.filter { firesToday(it, now = now, calendar = calendar) }.sumOf { entry ->
                resolveDoseBands(entry).count { band ->
                    val sameDayEnd = if (band.endMinutes > 24 * 60) band.endMinutes - 24 * 60 else band.endMinutes
                    nowMins > sameDayEnd
                }
            }
        }

        internal fun resolveDoseBands(entry: ScheduleEntry): List<DoseBand> {
            if (entry.timesOfDay.isNotEmpty()) {
                return entry.timesOfDay.map { time ->
                    val key = String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
                    val explicit = entry.doseWindows?.firstOrNull { it.timeOfDay == key }
                    val start = explicit?.let { TimeOfDay.parse(it.start) }
                    val end = explicit?.let { TimeOfDay.parse(it.end) }
                    if (start != null && end != null) {
                        // An end before the start is past midnight. It has no other reading.
                        val startMinutes = minutes(start)
                        var endMinutes = minutes(end)
                        if (endMinutes < startMinutes) endMinutes += 24 * 60
                        return@map DoseBand(timeOfDay = time, startMinutes = startMinutes, endMinutes = endMinutes)
                    }
                    val anchor = minutes(time)
                    DoseBand(
                        timeOfDay = time,
                        startMinutes = maxOf(0, anchor - defaultOnTimeHalfWidthMinutes),
                        endMinutes = minOf(24 * 60 - 1, anchor + defaultOnTimeHalfWidthMinutes),
                    )
                }
            }

            var start = minutes(entry.windowStart)
            var end = entry.windowEnd?.let { minutes(it) } ?: effectiveWindowEndMinutes(entry)
            if (end == start) {
                start = maxOf(0, start - defaultOnTimeHalfWidthMinutes)
                end = minOf(24 * 60 - 1, end + defaultOnTimeHalfWidthMinutes)
            } else if (end < start) {
                end += 24 * 60
            }
            return listOf(DoseBand(timeOfDay = entry.windowStart, startMinutes = start, endMinutes = end))
        }

        // MARK: Grace / window-end fallback

        /** The end of the window, or its start plus the grace the engine uses. */
        internal fun effectiveWindowEndMinutes(entry: ScheduleEntry): Int {
            if (entry.windowEnd != null && minutes(entry.windowEnd) != minutes(entry.windowStart)) return minutes(entry.windowEnd)
            val graceMinutes = (MedicationRecurrenceEngine.graceSeconds(entry) / 60).toInt()
            return minutes(entry.windowStart) + graceMinutes
        }

        // MARK: Cadence weekday gate

        /** Only a plan with weekdays has a day off here; the others are left to the next dose. */
        internal fun firesToday(entry: ScheduleEntry, now: Instant, calendar: Calendar): Boolean {
            val today = Weekday.fromRawValue(calendar.weekday(now) - 1) ?: return true
            return when (val cadence = entry.cadence) {
                is Cadence.Weekdays -> cadence.days.isEmpty() || today in cadence.days
                is Cadence.EveryNWeeks -> cadence.days.isEmpty() || today in cadence.days
                is Cadence.Legacy -> cadence.days.isNullOrEmpty() || today in cadence.days
                is Cadence.Daily, is Cadence.Monthly, is Cadence.EveryNMonths, is Cadence.Yearly, is Cadence.Rolling,
                is Cadence.OneShot, is Cadence.AsNeeded, is Cadence.Cyclic,
                -> true
            }
        }

        /** A week off has no dose. Of a rule the app does not know only the server can say which day has one. */
        private fun hasDose(on: Instant, entry: ScheduleEntry, medication: Medication, calendar: Calendar, timeZone: ZoneId, now: Instant): Boolean = when {
            entry.unreadRule != null -> medication.nextDueAt?.let { calendar.isDate(it, inSameDayAs = on) } ?: false
            entry.cadence is Cadence.Cyclic ->
                MedicationRecurrenceEngine.firesOn(on, entry, MedicationRecurrenceEngine.Context(medication, timeZone, now).copy(serverNextDueAt = null))
            else -> true
        }

        // MARK: Minute helpers

        private fun minutes(time: TimeOfDay): Int = time.hour * 60 + time.minute

        private fun minutesOfDay(date: Instant, calendar: Calendar): Int = calendar.hour(date) * 60 + calendar.minute(date)

        private fun priority(status: MedicationWindowStatus): Int = when (status) {
            inWindow -> 3
            late -> 2
            veryLate -> 1
        }
    }
}

/**
 * When the window of the dose at [slot] opens, where the plan has one of its own for it. Null where the usual hour
 * applies. [timeZone] is the one of the account.
 */
fun Medication.windowOpens(slot: Instant, timeZone: ZoneId): Instant? {
    val local = slot.atZone(timeZone).toLocalTime()
    val time = TimeOfDay(local.hour, local.minute)
    val window = schedule.entries.flatMap { it.doseWindows.orEmpty() }.firstOrNull { TimeOfDay.parse(it.timeOfDay) == time } ?: return null
    val start = TimeOfDay.parse(window.start) ?: return null
    // A window that starts after its dose starts on the evening before.
    val ahead = Math.floorMod((time.hour - start.hour) * 60 + time.minute - start.minute, 24 * 60)
    return slot.minusSeconds(ahead * 60L)
}
