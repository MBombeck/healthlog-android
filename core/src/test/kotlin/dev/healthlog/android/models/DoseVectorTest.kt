package dev.healthlog.android.models

import dev.healthlog.android.CoreVectors
import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.screens.medications.CadenceKind
import dev.healthlog.android.screens.medications.MedicationCadenceLogic
import dev.healthlog.android.screens.medications.MedicationFormLogic
import dev.healthlog.android.screens.medications.MedicationScheduleRows
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test

/** The rhythm of the doses, against the iOS code: both changes of the clocks in seven zones. */
class DoseVectorTest {
    @Test
    fun `which doses a plan has`() = compare("doses", "occurrences", "plan") { row ->
        val medication = row.medication()
        val entry = medication.schedule.entries[0]
        val from = row.instant("from")
        val to = row.instant("to")
        val context = MedicationRecurrenceEngine.Context(medication, timeZone = row.zone(), now = from)
        val occurrences = MedicationRecurrenceEngine.occurrences(from..to, entry = entry, context = context)
            .map { listOf(it.at, it.graceUntil, MedicationFormLogic.formatTime(it.timeOfDay)) }
        val next = MedicationRecurrenceEngine.nextOccurrence(after = from, entry = entry, context = context)?.at
        // Where the clocks change, the answers of iOS 1.8.0 are moved to the rule since then, and have to be these to the millisecond.
        val meant = row.list("occurrences").map { it.jsonArray }.map { (at, until, time) ->
            val ios = Instant.ofEpochMilli(at.jsonPrimitive.long)
            val moved = CoreVectors.byTheRule(ios, checkNotNull(TimeOfDay.parse(time.jsonPrimitive.content)), row.zone())
            moved to listOf(moved, Instant.ofEpochMilli(until.jsonPrimitive.long).plusMillis(moved.toEpochMilli() - ios.toEpochMilli()), time)
        }.sortedBy { it.first }.map { it.second }
        val nextMeant = row.instantOrNull("next")?.let { ios -> entry.effectiveTimes.map { CoreVectors.byTheRule(ios, it, row.zone()) } }.orEmpty()
        mapOf(
            "occurrences" to if (CoreVectors.same(CoreVectors.json(meant), CoreVectors.json(occurrences))) row["occurrences"] else occurrences,
            "next" to if (next in nextMeant) row["next"] else next,
            "firesOn" to MedicationRecurrenceEngine.firesOn(day = from, entry = entry, context = context),
            "expected" to medication.schedule.expectedDoses(from = from, to = to, context = context),
            "expectedByWeek" to medication.schedule.expectedDoses(from = from, to = to, calendar = Calendar(row.zone())),
            "repeats" to MedicationRecurrenceEngine.repeatingRuleFits(context = context, now = from, endHorizon = 7 * 86400.0),
        )
    }

    @Test
    fun `recurrence rules`() = compare("doses", "rules") { row ->
        val cadence = RRULE.parseCadence(row.text("rule"))
        mapOf(
            "cadence" to cadence?.let { describe(it) },
            "encoded" to cadence?.let { RRULE.encode(it) },
            "less" to cadence?.isWeeklyOrLowerFrequency,
        )
    }

    @Test
    fun `weekdays as text`() = compare("doses", "weekdays") { row ->
        val parsed = MedicationScheduleRecurrence.parse(row.text("value"))
        mapOf("days" to parsed.daysOfWeek, "weeks" to parsed.intervalWeeks)
    }

    @Test
    fun `times as text`() = compare("doses", "times") { row ->
        mapOf(
            "parsed" to TimeOfDay.parse(row.text("value"))?.let { MedicationFormLogic.formatTime(it) },
            "ledger" to IntakeSlotAttribution.parseTime(row.text("value"))?.let { MedicationFormLogic.formatTime(it) },
        )
    }

    @Test
    fun `the picker and back`() = compare("doses", "cadenceForms", "plan") { row ->
        val medication = row.medication()
        val calendar = Calendar(row.zone())
        val entries = medication.schedule.entries
        val (kind, sub) = MedicationCadenceLogic.infer(from = medication, now = row.instant("now"), calendar = calendar)
        val value = MedicationCadenceLogic.encode(kind, sub, calendar = calendar)
        val asNeeded = kind == CadenceKind.asNeeded
        val times = if (asNeeded) emptyList() else entries.flatMap { it.timesOfDay }
        val written = MedicationCadenceLogic.scheduleWrite(
            value = value,
            times = times,
            graceMinutes = if (asNeeded) null else 45,
            existingDoseWindows = entries.flatMap { it.doseWindows.orEmpty() },
            slotUnitsPerDose = MedicationCadenceLogic.rawSlotUnitsPerDose(from = entries),
            slotEchoes = MedicationScheduleRows.slotEchoes(from = entries),
        )
        mapOf(
            "kind" to kind.rawValue,
            "rrule" to value.rrule,
            "rolling" to value.rollingIntervalDays,
            "yearly" to sub.yearlyDate,
            "valid" to MedicationCadenceLogic.isCadenceValid(value, times = times, startsOn = null, endsOn = null, graceMinutes = null),
            "schedules" to hlJson.encodeToJsonElement(written.schedules),
            "asNeeded" to written.asNeeded,
            "editable" to MedicationScheduleRows.isEditableAsOne(entries),
            "weekly" to medication.schedule.isWeeklyCadence,
            "effective" to MedicationCadenceLogic.serverEffectiveUnitsPerDose(from = entries),
        )
    }

    @Test
    fun `due and overdue`() = compare("windows", "status", "name") { row ->
        val medication = row.medication()
        val now = row.instant("now")
        mapOf(
            "status" to MedicationWindowStatus.reduce(medication, now = now, timeZone = row.zone())?.name,
            "strict" to MedicationWindowStatus.reduce(medication, now = now, timeZone = row.zone(), thresholds = MedicationReminderThresholds(30, 90))?.name,
            "fallback" to MedicationWindowStatus.serverOverdueFallback(medication, now = now)?.name,
        )
    }

    @Test
    fun `the server's three moments`() = compare("windows", "phases") { row ->
        val state = ServerDoseState(
            state = "due",
            dueAt = row.instantOrNull("dueAt"),
            overdueSince = row.instantOrNull("overdueSince"),
            missedAfter = row.instantOrNull("missedAfter"),
        )
        mapOf("phase" to state.phase(at = row.instant("now"))?.name)
    }

    @Test
    fun `there are enough of them`() {
        val groups = listOf("doses" to "occurrences", "windows" to "status", "slots" to "attributions", "charts" to "domains", "charts" to "values")
        check(groups.sumOf { (file, group) -> CoreVectors.rows(file, group).size } > 500)
    }
}

internal fun describe(days: Set<Weekday>?): String = days?.map { it.rawValue }?.sorted()?.joinToString(",") ?: "none"

internal fun describe(cadence: Cadence): String = when (cadence) {
    is Cadence.Daily -> "daily"
    is Cadence.Weekdays -> "weekdays ${describe(cadence.days)}"
    is Cadence.EveryNWeeks -> "everyNWeeks ${cadence.interval} ${describe(cadence.days)}"
    is Cadence.Monthly -> "monthly ${cadence.day}"
    is Cadence.EveryNMonths -> "everyNMonths ${cadence.interval} ${cadence.day}"
    is Cadence.Yearly -> "yearly ${cadence.month} ${cadence.day}"
    is Cadence.Rolling -> "rolling ${cadence.intervalDays}"
    is Cadence.OneShot -> "oneShot"
    is Cadence.AsNeeded -> "asNeeded"
    is Cadence.Cyclic -> "cyclic ${cadence.weeksOn} ${cadence.weeksOff}"
    is Cadence.Legacy -> "legacy ${describe(cadence.days)} ${cadence.intervalWeeks}"
}
