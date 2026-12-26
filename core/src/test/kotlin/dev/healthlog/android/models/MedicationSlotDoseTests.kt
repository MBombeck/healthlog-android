package dev.healthlog.android.models

import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which plan a dose belongs to, and how much of the medication that is. */
class MedicationSlotDoseTests {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val eight = TimeOfDay(8, 0)
    private val seePlan get() = localized("med.dose.amount.byPlan")
    private val other get() = localized("med.dose.amount.other")

    /** December 2026 on Berlin's clock. The 21st is a Monday. */
    private fun at(day: Int, hour: Int = 8, minute: Int = 0): Instant = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, berlin).toInstant()

    private fun plan(vararg times: TimeOfDay = arrayOf(eight), cadence: Cadence = Cadence.Daily, dose: String? = null, units: Double? = null, unreadRule: String? = null) =
        ScheduleEntry(cadence = cadence, timesOfDay = times.toList(), windowStart = times.first(), dose = dose, unitsPerDose = units, resolvedUnitsPerDose = units, unreadRule = unreadRule)

    private fun on(vararg days: Int) = Cadence.Weekdays(days.map { checkNotNull(Weekday.fromRawValue(it)) }.toSet())

    private fun medication(vararg plans: ScheduleEntry, dose: String = "10 mg") =
        Medication(id = "m1", name = "Ramipril", dose = dose, schedule = MedicationSchedule(entries = plans.toList()), startsOn = at(1, 0), createdAt = at(1, 0))

    private fun Medication.at(slot: Instant?) = plannedDose(slot, berlin).text

    @Test
    fun `the plan names its own amount`() {
        val two = medication(plan(dose = " 5 mg "), plan(TimeOfDay(20, 0)))
        assertEquals("5 mg", two.at(at(22)))
        assertEquals("the one without takes that of the medication", "10 mg", two.at(at(22, 20)))
        assertEquals("the medication as a whole", seePlan, two.at(null))
        assertEquals(seePlan, two.shownDose)
        assertEquals("one plan speaks for all of it", "5 mg", medication(plan(dose = "5 mg")).shownDose)
        assertEquals("10 mg", medication().shownDose)
    }

    @Test
    fun `two plans at the same time of day are told apart by the day`() {
        // Monday to Friday, and the weekend.
        val split = medication(plan(cadence = on(1, 2, 3, 4, 5), dose = "5 mg"), plan(cadence = on(0, 6), dose = "20 mg"))
        assertEquals(List(5) { "5 mg" } + List(2) { "20 mg" }, (21..27).map { split.at(at(it)) })
    }

    @Test
    fun `where only the units differ the number is named, if the unit is known`() {
        val tablets = medication(plan(), plan(TimeOfDay(20, 0), units = 2.0), dose = "1 tablets")
        assertEquals(MedicationDoseText.shown("1 tablets"), tablets.at(at(22)))
        assertEquals("2\u00A0${MedicationDoseUnit.tablets.label(isOne = false)}", tablets.at(at(22, 20)))
        // Strength is never worked out: two tablets of 10 mg are not written as 20 mg.
        val strength = medication(plan(), plan(TimeOfDay(20, 0), units = 2.0))
        assertEquals("the number of the medication is often only the default", other, strength.at(at(22)))
        assertEquals(other, strength.at(at(22, 20)))
        assertFalse(strength.plannedDose(at(22, 20), berlin).isNamed)
        assertEquals("nothing for a form to fill in", "", strength.plannedDose(at(22, 20), berlin).stored)
        // "2 tablets" of a medication that takes one unit: what a unit is, nobody knows.
        assertEquals(other, medication(plan(units = 3.0), plan(TimeOfDay(20, 0)), dose = "2 tablets").at(at(22)))
    }

    @Test
    fun `plans that all take the same number take what the medication says`() {
        // 10 mg are two tablets of 5 mg here; the medication still says one unit.
        val same = medication(plan(units = 2.0), plan(TimeOfDay(20, 0), units = 2.0))
        assertEquals(listOf("10 mg", "10 mg", "10 mg"), listOf(at(22), at(22, 20), null).map { same.at(it) })
        assertEquals("a unit that is sure is counted first", "2\u00A0${MedicationDoseUnit.tablets.label(isOne = false)}", medication(plan(units = 2.0), dose = "1 tablets").at(at(22)))
    }

    @Test
    fun `an amount of the medication does not stand for another number`() {
        // 5 mg are one unit, and the evening takes two.
        val evening = medication(plan(dose = "5 mg"), plan(TimeOfDay(20, 0), units = 2.0), dose = "5 mg")
        assertEquals(listOf("5 mg", other), listOf(evening.at(at(22)), evening.at(at(22, 20))))
        // With the same number everywhere, those with a text too, it is.
        val same = medication(plan(dose = "12 mg", units = 2.0), plan(TimeOfDay(20, 0), units = 2.0))
        assertEquals(listOf("12 mg", "10 mg"), listOf(same.at(at(22)), same.at(at(22, 20))))
        assertEquals("the text counts two and the plans three", other, medication(plan(units = 3.0), dose = "2 tablets").at(at(22)))
        assertEquals(MedicationDoseText.shown("2 tablets"), medication(plan(units = 2.0), dose = "2 tablets").at(at(22)))
    }

    @Test
    fun `who set no number for any time reads the text of the medication`() {
        val text = MedicationDoseText.shown("2 tablets")
        // The number of the medication is one, often only the default, and the server hands it down to the plan.
        val served = plan().copy(resolvedUnitsPerDose = 1.0)
        for (plan in listOf(plan(), served)) assertEquals(text, medication(plan, dose = "2 tablets").at(at(22)))
        val beside = medication(served, plan(TimeOfDay(20, 0), dose = "5 mg", units = 3.0), dose = "2 tablets")
        assertEquals("a number beside a text of its own changes nothing", text, beside.at(at(22)))
        val one = medication(served, plan(TimeOfDay(20, 0), units = 2.0), dose = "2 tablets")
        assertEquals("one number set is enough to doubt it", other, one.at(at(22)))
    }

    @Test
    fun `a text of the plan that its own number contradicts is not shown`() {
        assertEquals(other, medication(plan(dose = "1 tablets", units = 2.0)).at(at(22)))
        assertEquals(MedicationDoseText.shown("2 tablets"), medication(plan(dose = "2 tablets", units = 2.0)).at(at(22)))
        assertEquals("no number of its own says nothing against it", MedicationDoseText.shown("2 tablets"), medication(plan(dose = "2 tablets")).at(at(22)))
        assertEquals("a strength counts no units", "5 mg", medication(plan(dose = "5 mg", units = 2.0)).at(at(22)))
        // What the server made of a plan without a choice is no choice.
        val resolved = plan(dose = "2 tablets").copy(resolvedUnitsPerDose = 1.0)
        assertEquals(MedicationDoseText.shown("2 tablets"), medication(resolved).at(at(22)))
    }

    @Test
    fun `two plans that meet name no amount unless they agree`() {
        val both = medication(plan(dose = "5 mg"), plan(cadence = Cadence.Weekdays(Weekday.entries.toSet()), dose = "20 mg"))
        assertEquals(seePlan, both.at(at(22)))
        assertFalse(both.plannedDose(at(22), berlin).isNamed)
        assertEquals("two hints are two amounts", seePlan, medication(plan(units = 2.0), plan(units = 3.0)).at(at(22)))
        assertEquals("5 mg", medication(plan(dose = "5 mg"), plan(dose = "5 mg")).at(at(22)))
    }

    private fun asNeeded(dose: String? = null, units: Double? = null) = plan(cadence = Cadence.AsNeeded, dose = dose, units = units)

    private val Medication.unplanned get() = MedicationSlotDose.unplanned(this)

    @Test
    fun `a dose without a time takes the amount of the row as needed`() {
        assertEquals("5 mg", medication(asNeeded(dose = "5 mg")).unplanned.stored)
        val beside = medication(plan(dose = "20 mg"), asNeeded(dose = "5 mg", units = 2.0))
        assertEquals("also beside a fixed plan", "5 mg", beside.unplanned.stored)
        assertEquals("which keeps its own", "20 mg", beside.at(at(22)))
        assertEquals("the head of a medication taken only as needed", "5 mg", medication(asNeeded(dose = "5 mg")).shownDose)
        assertEquals("without either it is the medication's", "10 mg", medication(asNeeded()).unplanned.stored)
        assertEquals("two that agree are one", "5 mg", medication(asNeeded(dose = "5 mg"), asNeeded(dose = " 5 mg", units = 1.0)).unplanned.stored)
    }

    @Test
    fun `a row as needed without a text goes by its number`() {
        val two = medication(asNeeded(units = 2.0), dose = "1 tablets").unplanned
        assertEquals("never one tablet, as the medication says", "2\u00A0${MedicationDoseUnit.tablets.label(isOne = false)}", two.text)
        assertEquals("10 mg are one unit in the morning", other, medication(plan(), asNeeded(units = 2.0)).unplanned.text)
        assertEquals("1 tablets with two units", other, medication(asNeeded(dose = "1 tablets", units = 2.0)).unplanned.text)
    }

    @Test
    fun `without a row as needed it is the medication's, never that of a fixed plan`() {
        assertEquals("10 mg", medication(plan(dose = "5 mg")).unplanned.stored)
        assertEquals("10 mg", medication(plan(units = 2.0)).unplanned.stored)
        assertEquals("10 mg", medication().unplanned.stored)
    }

    @Test
    fun `where every plan counts from the last dose an additional one is theirs`() {
        fun rolling(dose: String? = null, units: Double? = null) = plan(cadence = Cadence.Rolling(3), dose = dose, units = units)
        assertEquals("5 mg", medication(rolling(dose = "5 mg")).unplanned.stored)
        assertEquals("5 mg", medication(rolling(dose = "5 mg"), rolling(dose = "5 mg")).unplanned.stored)
        val different = medication(rolling(dose = "5 mg"), rolling(dose = "20 mg")).unplanned
        assertEquals(listOf(seePlan, ""), listOf(different.text, different.stored))
        assertEquals("not beside a plan with fixed times", "10 mg", medication(rolling(dose = "5 mg"), plan(dose = "20 mg")).unplanned.stored)
        assertEquals("a row as needed comes first", "7 mg", medication(rolling(dose = "5 mg"), asNeeded(dose = "7 mg")).unplanned.stored)
    }

    @Test
    fun `rows as needed that do not agree leave the field empty`() {
        for (second in listOf(asNeeded(dose = "20 mg"), asNeeded(dose = "5 mg", units = 2.0), asNeeded())) {
            val dose = medication(asNeeded(dose = "5 mg"), second).unplanned
            assertEquals("", dose.stored)
            assertEquals(seePlan, dose.text)
        }
    }

    @Test
    fun `the form fills in the dose it writes for`() {
        val both = medication(plan(dose = "20 mg"), asNeeded(dose = "5 mg"))
        fun filled(medication: Medication, attribution: IntakeSlotAttribution) = IntakeSlotAttribution.configuredDose(medication, attribution, berlin)
        val slot = IntakeSlotAttribution.Slot(eight, at(22), gapMinutes = 0.0)
        assertEquals("20 mg", filled(both, IntakeSlotAttribution.Counted(slot)).stored)
        assertEquals("5 mg", filled(both, IntakeSlotAttribution.Extra(near = null)).stored)
        assertEquals("not known which of the two it is", seePlan, filled(both, IntakeSlotAttribution.Unresolved).text)
        assertEquals("both take the same", "10 mg", filled(medication(plan()), IntakeSlotAttribution.Unresolved).stored)
        // Left as it stands nothing is sent, and the server books what its plan says.
        for (medication in listOf(both, medication(asNeeded(dose = "5 mg"), asNeeded(dose = "20 mg")))) {
            val dose = filled(medication, IntakeSlotAttribution.Extra(near = null)).stored
            val write = IntakeFormWrite(IntakeSlotAttribution.Extra(near = null), at(22), skipped = false, dose = dose, configuredDose = dose)
            assertNull(write.doseTaken)
        }
    }

    @Test
    fun `a rhythm this phone cannot be sure of is not left out`() {
        val rolling = medication(plan(dose = "5 mg"), plan(cadence = Cadence.Rolling(3), dose = "20 mg"))
        assertEquals(seePlan, rolling.at(at(22)))
        val unread = medication(plan(dose = "5 mg"), plan(cadence = Cadence.Monthly(1), dose = "20 mg", unreadRule = "FREQ=MONTHLY;BYMONTHDAY=1,15"))
        assertEquals(seePlan, unread.at(at(15)))
        assertEquals("at another time it plays no part", "7 mg", medication(plan(TimeOfDay(20, 0), dose = "7 mg"), plan(cadence = Cadence.Rolling(3), dose = "20 mg")).at(at(22, 20)))
    }

    @Test
    fun `a time that is in no plan gets no amount guessed`() {
        assertEquals(seePlan, medication(plan(dose = "5 mg"), plan(TimeOfDay(20, 0), dose = "20 mg")).at(at(22, 13)))
    }

    @Test
    fun `an amount stands behind the name, a hint after a comma`() {
        val planned = medication(plan(dose = "5 mg")).plannedDose(at(22), berlin)
        assertTrue(planned.isNamed)
        assertEquals("Ramipril 5 mg", planned.behind("Ramipril"))
        assertEquals("Ramipril, hint", PlannedDose("hint", stored = "").behind("Ramipril"))
        assertEquals("Ramipril", PlannedDose("", stored = "").behind("Ramipril"))
    }
}
