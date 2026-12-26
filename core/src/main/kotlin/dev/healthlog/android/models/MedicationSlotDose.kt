package dev.healthlog.android.models

import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.localized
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
}

/**
 * **The amount of one dose.** A medication can have several plans, half a tablet in the morning and a whole one at
 * night, and `Medication.dose` is then wrong for at least one of them. No page reads it for a dose of the plan.
 *
 * The order is the same in every client:
 * 1. Where plans with different amounts meet, none is named.
 * 2. A plan with a dose of its own names that.
 * 3. Where the medication counts its units itself ("1 tablets", one unit a dose), the number of the plan is named.
 * 4. Where the plans without a text of their own all take the same number, they take what the medication says: "10 mg"
 *    can be two tablets of 5 mg, and the number of the medication is often only the default.
 * 5. Anything else is another amount, and which one stands in the plan. Strength is never worked out.
 */
object MedicationSlotDose {
    /** [slot]: the time of the dose, on the clock of [zone]. Null asks for the medication as a whole. */
    fun of(medication: Medication, slot: Instant?, zone: ZoneId = HLClock.zone()): PlannedDose {
        val plans = plans(medication)
        val meant = if (slot == null || plans.size < 2) plans else meant(plans, medication, slot, zone)
        // Two that name no amount are still two amounts when the numbers differ.
        val amounts = meant.map { entry -> of(entry, medication).let { it to if (it.isNamed) null else units(entry, medication) } }.distinct()
        return when (amounts.size) {
            0 -> named(medication.dose)
            1 -> amounts.single().first
            else -> PlannedDose(localized("med.dose.amount.byPlan"), stored = "")
        }
    }

    /** What one plan of the medication takes. */
    fun of(entry: ScheduleEntry, medication: Medication): PlannedDose {
        if (!entry.dose.isNullOrBlank()) return named(entry.dose)
        val units = units(entry, medication)
        val unit = countedUnit(medication)
        return when {
            unit != null && isSame(units, medication.effectiveUnitsPerDose) -> named(medication.dose)
            unit != null -> "${MedicationUnitsPerDose.from(units).label}\u00A0${unit.label(isOne = units <= 1)}".let { PlannedDose(it, stored = it) }
            plans(medication).filter { it.dose.isNullOrBlank() }.all { isSame(units(it, medication), units) } -> named(medication.dose)
            else -> PlannedDose(localized("med.dose.amount.other"), stored = "")
        }
    }

    /** How many units one plan takes. */
    fun units(entry: ScheduleEntry, medication: Medication): Double =
        (entry.resolvedUnitsPerDose ?: entry.unitsPerDose)?.takeIf { it > 0 } ?: medication.effectiveUnitsPerDose

    fun plans(medication: Medication): List<ScheduleEntry> = medication.displaySchedule.entries.filter { it.cadence != Cadence.AsNeeded }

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

    /** The unit the dose of the medication counts in, when its number is that of one dose. Never taken from the form it comes in. */
    private fun countedUnit(medication: Medication): MedicationDoseUnit? =
        MedicationDoseText.split(medication.dose)?.takeIf { (amount, _) -> isSame(amount.value, medication.effectiveUnitsPerDose) }?.second

    private fun named(dose: String): PlannedDose = dose.trim().let { PlannedDose(MedicationDoseText.shown(it), stored = it) }

    private fun isSame(one: Double, other: Double): Boolean = abs(one - other) < 0.0005
}

/** The dose that belongs to one time of the plan. */
fun Medication.plannedDose(slot: Instant?, zone: ZoneId = HLClock.zone()): PlannedDose = MedicationSlotDose.of(this, slot, zone)
