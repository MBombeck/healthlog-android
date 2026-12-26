package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** How much is taken. [stored] is the text a form fills in, empty where [text] is only a hint. */
data class PlannedDose(val text: String, val stored: String) {
    /** False: [text] names no amount, it points to the plan. */
    val isNamed: Boolean
        get() = text.isEmpty() || stored.isNotEmpty()

    /** Behind a name: "Name 10 mg", and a hint after a comma. */
    fun behind(name: String): String = when {
        text.isEmpty() -> name
        isNamed -> "$name $text"
        else -> "$name, $text"
    }

    companion object {
        /** Nobody knows how much it is, so nothing is said. */
        val unknown = PlannedDose(text = "", stored = "")
    }
}

/**
 * **The amount of one dose.** A medication can have several plans, half a tablet in the morning and a whole one at
 * night, and `Medication.dose` is then wrong for at least one of them. No page reads it for a dose of the plan.
 *
 * The order is the same in every client:
 * 1. Where plans with different amounts meet, none is named.
 * 2. A plan with a dose of its own names that, unless its own number of units says something else ("1 tablets", two units).
 * 3. While no plan without a text has a number of its own, they all take what the medication says, whatever it counts.
 * 4. Where the medication counts its units itself ("1 tablets", one unit a dose), the number of the plan is named.
 * 5. Plans without a text of their own take what the medication says while they all take the same number, and that is
 *    the one of the medication or the one of every plan: "10 mg" can be two tablets of 5 mg everywhere. Never where the
 *    text itself counts another number.
 * 6. Anything else is another amount, and which one stands in the plan. Strength is never worked out.
 *
 * A dose without a time in the plan is [unplanned]: it never takes the amount of a plan with fixed times.
 *
 * All of it is for a server that does not name the amount itself, see [SlotDoseAnswer].
 */
object MedicationSlotDose {
    /** [slot]: the time of the dose, on the clock of [zone]. Null asks for the medication as a whole. */
    fun of(medication: Medication, slot: Instant?, zone: ZoneId = HLClock.zone()): PlannedDose {
        val plans = plans(medication)
        if (plans.isEmpty()) return unplanned(medication)
        val meant = if (slot == null || plans.size < 2) plans else meant(plans, medication, slot, zone)
        // Two that name no amount are still two amounts when the numbers differ.
        val amounts = meant.map { entry -> of(entry, medication).let { it to if (it.isNamed) null else units(entry, medication) } }.distinct()
        return when (amounts.size) {
            1 -> amounts.single().first
            else -> PlannedDose(localized("med.dose.amount.byPlan"), stored = "")
        }
    }

    /**
     * A dose without a time in the plan: what the rows "as needed" say, also beside fixed plans, and without any what the
     * medication says. Rows that do not agree name nothing, and the field stays empty. Where every plan counts from the
     * last dose, each one taken is a dose of theirs, an additional one too.
     */
    fun unplanned(medication: Medication): PlannedDose {
        val meant = asNeeded(medication).ifEmpty { plans(medication).takeIf { plans -> plans.all { it.cadence is Cadence.Rolling } }.orEmpty() }
        val rows = meant.distinctBy { it.dose?.trim().orEmpty() to MedicationUnitsPerDose.from(units(it, medication)) }
        return when (rows.size) {
            0 -> named(medication.dose)
            1 -> of(rows.single(), medication)
            else -> PlannedDose(localized("med.dose.amount.byPlan"), stored = "")
        }
    }

    /** What one plan of the medication takes. */
    fun of(entry: ScheduleEntry, medication: Medication): PlannedDose {
        val hint = PlannedDose(localized("med.dose.amount.other"), stored = "")
        if (!entry.dose.isNullOrBlank()) {
            val own = entry.unitsPerDose
            val counted = MedicationDoseText.split(entry.dose)?.first?.value
            return if (own != null && counted != null && !isSame(own, counted)) hint else named(entry.dose)
        }
        // A row "as needed" is weighed against every other one: 10 mg are not two tablets where the morning takes one.
        val plans = plans(medication) + if (entry.cadence == Cadence.AsNeeded) asNeeded(medication) else emptyList()
        val silent = plans.filter { it.dose.isNullOrBlank() }
        // The raw choice, not what the server made of it: who set nothing for a time is never sent to look it up.
        if (silent.all { it.unitsPerDose == null }) return named(medication.dose)
        val units = units(entry, medication)
        val (amount, unit) = MedicationDoseText.split(medication.dose) ?: (null to null)
        val usual = medication.effectiveUnitsPerDose
        if (amount != null && unit != null && isSame(amount.value, usual)) {
            if (isSame(units, usual)) return named(medication.dose)
            return counted(units, unit)
        }
        fun List<ScheduleEntry>.allTakeIt() = all { isSame(units(it, medication), units) }
        val isThatOfTheMedication = silent.allTakeIt() && (isSame(units, usual) || plans.allTakeIt()) &&
            (amount == null || isSame(amount.value, units))
        return if (isThatOfTheMedication) named(medication.dose) else hint
    }

    /** How many units one plan takes. */
    fun units(entry: ScheduleEntry, medication: Medication): Double =
        (entry.unitsPerDose ?: entry.resolvedUnitsPerDose)?.takeIf { it > 0 } ?: medication.effectiveUnitsPerDose

    fun plans(medication: Medication): List<ScheduleEntry> = medication.displaySchedule.entries.filter { it.cadence != Cadence.AsNeeded }

    fun asNeeded(medication: Medication): List<ScheduleEntry> = medication.displaySchedule.entries.filter { it.cadence == Cadence.AsNeeded }

    /**
     * The plans that have a dose at [slot], by day and rhythm and not by the time alone. A rolling plan moves on with
     * every dose, and of a rule read in part only the server knows the days: those count wherever the time fits.
     * Without any (the plan was changed since) all of them do, so a single amount is named only when they agree.
     */
    private fun meant(plans: List<ScheduleEntry>, medication: Medication, slot: Instant, zone: ZoneId): List<ScheduleEntry> {
        val context = MedicationRecurrenceEngine.Context(medication, zone)
        val clock = slot.atZone(zone)
        val time = TimeOfDay(clock.hour, clock.minute)
        return plans.filter { entry ->
            val isUncertain = entry.cadence is Cadence.Rolling || entry.unreadRule != null
            isUncertain && time in entry.effectiveTimes ||
                MedicationRecurrenceEngine.occurrences(slot.minusSeconds(30)..slot.plusSeconds(29), entry, context).isNotEmpty()
        }.ifEmpty { plans }
    }

    internal fun counted(units: Double, unit: MedicationDoseUnit): PlannedDose =
        "${MedicationUnitsPerDose.from(units).label}\u00A0${unit.label(isOne = units <= 1)}".let { PlannedDose(it, stored = it) }

    internal fun named(dose: String): PlannedDose = dose.trim().let { PlannedDose(MedicationDoseText.shown(it), stored = it) }

    private fun isSame(one: Double, other: Double): Boolean = abs(one - other) < 0.0005
}

/** The dose that belongs to one time of the plan. The server's word goes first where it names that dose as the next one. */
fun Medication.plannedDose(slot: Instant?, zone: ZoneId = HLClock.zone()): PlannedDose {
    val isNext = slot != null && nextDueAt != null && abs(slot.timeIntervalSince(nextDueAt)) < 60
    return (if (isNext) nextDose else SlotDoseAnswer.unsaid).or { MedicationSlotDose.of(this, slot, zone) }
}
