package dev.healthlog.android.models

import dev.healthlog.android.screens.medications.MedicationDetailDoseActions
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The amount the server names for one dose, and what holds while it names none. */
class SlotDoseTests {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val eight = Instant.parse("2026-12-24T07:00:00Z")
    private val seePlan get() = localized("med.dose.amount.byPlan")
    private val other get() = localized("med.dose.amount.other")

    private val medication = Medication(
        id = "a", name = "A", dose = "10 mg",
        schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = Cadence.Daily, timesOfDay = listOf(TimeOfDay(8, 0)), windowStart = TimeOfDay(8, 0)))),
    )

    private fun answer(field: String): SlotDoseAnswer = row(field).slotDose

    private fun row(fields: String, status: String = "pending"): MedicationIntake =
        hlJson.decodeFromString("""{"id":"1","medicationId":"a","scheduledAt":"2026-12-24T07:00:00Z","status":"$status"${if (fields.isEmpty()) "" else ",$fields"}}""")

    private fun shown(slotDose: String): PlannedDose = answer(""""slotDose":$slotDose""").or { error("The server has said it") }

    @Test
    fun `in this order - two at once, the text, the counted units, the hint`() {
        assertEquals(PlannedDose(seePlan, stored = ""), shown("""{"dose":"5 mg","units":1,"unit":"tablets","differs":true,"ambiguous":true}"""))
        assertEquals(PlannedDose("5 mg", stored = "5 mg"), shown("""{"dose":"5 mg","units":2,"unit":"tablets","differs":true,"ambiguous":false}"""))
        val two = MedicationSlotDose.counted(2.0, MedicationDoseUnit.tablets)
        assertEquals(two, shown("""{"dose":null,"units":2,"unit":"tablets","differs":true,"ambiguous":false}"""))
        assertTrue(two.isNamed)
        assertEquals("no unit, so no number", PlannedDose(other, stored = ""), shown("""{"dose":null,"units":2,"unit":null,"differs":true,"ambiguous":false}"""))
        assertEquals("one this app does not know", PlannedDose(other, stored = ""), shown("""{"dose":null,"units":2,"unit":"spoons","differs":true,"ambiguous":false}"""))
        assertEquals(PlannedDose.unknown, shown("""{"dose":null,"units":2,"unit":null,"differs":false,"ambiguous":false}"""))
    }

    @Test
    fun `a null shows no amount, and only without the field the app works it out`() {
        assertEquals(PlannedDose.unknown, shown("null"))
        assertEquals("a shape nobody knows", PlannedDose.unknown, shown("7"))
        assertEquals("own", answer("").or { PlannedDose("own", "own") }.text)
        assertEquals("a name without an amount", "A", PlannedDose.unknown.behind("A"))
    }

    @Test
    fun `what the server said, and that it said nothing, survives the cache`() {
        for (fields in listOf("", """"slotDose":null""", """"slotDose":{"dose":"5 mg","units":0.5,"unit":null,"differs":true,"ambiguous":false},"doseTaken":"5 mg"""")) {
            val row = row(fields)
            assertEquals(row, hlJson.decodeFromString<MedicationIntake>(hlJson.encodeToString(row)))
        }
        for (answer in listOf(SlotDoseAnswer.unsaid, SlotDoseAnswer.of(null), SlotDoseAnswer.of(SlotDose(units = 2.0, unit = "tablets")))) {
            val kept = medication.copy(nextDueAt = eight, nextDose = answer)
            val text = hlJson.encodeToString(kept)
            assertEquals(kept, hlJson.decodeFromString<Medication>(text))
            assertEquals(answer.isSaid, "nextDose" in hlJson.parseToJsonElement(text).jsonObject)
        }
    }

    private fun list(fields: String): Medication = hlJson.decodeFromString<MedicationWireDTO>(
        """{"id":"a","name":"A","dose":"10 mg","schedules":[{"windowStart":"08:00","windowEnd":"09:00","timesOfDay":["08:00"],"rrule":"FREQ=DAILY"}],"nextDueAt":"2026-12-24T07:00:00.000Z"$fields}""",
    ).toDomain()

    @Test
    fun `the next dose is as much as the server says, every other one as the plan says`() {
        val named = list(""","nextDose":{"dose":"5 mg","units":null,"unit":null,"differs":true,"ambiguous":false}""")
        assertEquals("5 mg", named.plannedDose(eight, berlin).text)
        assertEquals("the day after", "10 mg", named.plannedDose(eight.plusSeconds(86_400), berlin).text)
        assertEquals("the medication as a whole", "10 mg", named.plannedDose(slot = null, berlin).text)
        assertEquals("", list(""","nextDose":null""").plannedDose(eight, berlin).text)
        assertEquals("an older server", "10 mg", list("").plannedDose(eight, berlin).text)
    }

    @Test
    fun `once the app names another dose as the next the answer goes`() {
        val named = list(""","nextDose":{"dose":"5 mg","units":null,"unit":null,"differs":true,"ambiguous":false}""")
        val taken = MedicationSettledDose("a", slotAt = eight, takenAt = eight, wasTaken = true)
        val after = MedicationNextDose.settling(named, listOf(taken), timeZone = berlin, now = eight.plusSeconds(60))
        assertFalse(after.nextDueAt == eight)
        assertEquals(SlotDoseAnswer.unsaid, after.nextDose)
    }

    /** As a server before 1.51 answers once the daily one of two plans is taken: the other plan at the same moment, open. */
    @Test
    fun `a taken slot that is listed again as an open one is not offered`() {
        val history = hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(
            """{"from":"2026-12-23T23:00:00Z","to":"2026-12-24T22:59:59Z","rows":[
                {"kind":"slot","at":"2026-12-24T07:00:00Z","timeOfDay":"08:00","status":"taken_on_time","state":"taken","intake":{"id":"e-1","scheduledFor":"2026-12-24T07:00:00Z","takenAt":"2026-12-24T07:00:00Z","skipped":false}},
                {"kind":"slot","at":"2026-12-24T07:00:00Z","timeOfDay":"18:00","status":"upcoming","state":"due"},
                {"kind":"slot","at":"2026-12-24T19:00:00Z","timeOfDay":"20:00","status":"upcoming","state":"upcoming"}]}""",
        )
        assertEquals(listOf(Instant.parse("2026-12-24T19:00:00Z")), IntakeSlotAttribution.openDaySlots(history).map { it.instant })
    }

    @Test
    fun `the history says it for its slots and for the earlier ones, and the form fills it in`() {
        val history = hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(
            """{"from":"2026-12-23T23:00:00Z","to":"2026-12-24T22:59:59Z","rows":[
                {"kind":"slot","at":"2026-12-24T07:00:00Z","timeOfDay":"08:00","status":"upcoming","slotDose":{"dose":"5 mg","units":null,"unit":null,"differs":true,"ambiguous":false}},
                {"kind":"slot","at":"2026-12-24T19:00:00Z","timeOfDay":"20:00","status":"upcoming"}],
               "earlierSlots":[{"at":"2026-12-24T11:00:00Z","timeOfDay":"12:00","slotDose":null}]}""",
        )
        assertEquals(history, hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(hlJson.encodeToString(history)))
        val slots = IntakeSlotAttribution.openDaySlots(history.slotsToEnter)
        fun filled(at: Instant): String {
            val attribution = IntakeSlotAttribution.resolve(at, IntakeSlotAttribution.DaySlots.Known(slots), skipped = false, countNear = true)
            return IntakeSlotAttribution.configuredDose(medication, attribution, berlin).stored
        }
        assertEquals("5 mg", filled(eight))
        assertEquals("said to be unknown", "", filled(Instant.parse("2026-12-24T11:00:00Z")))
        assertEquals("not said", "10 mg", filled(Instant.parse("2026-12-24T19:00:00Z")))
    }

    @Test
    fun `the current dose carries it too`() {
        val said = hlJson.decodeFromString<ComplianceCurrentDose>("""{"targetAt":"2026-12-24T07:00:00Z","slotDose":null}""")
        assertEquals(SlotDoseAnswer.of(null), said.slotDose)
        assertEquals(said, hlJson.decodeFromString<ComplianceCurrentDose>(hlJson.encodeToString(said)))
        assertEquals(SlotDoseAnswer.unsaid, hlJson.decodeFromString<ComplianceCurrentDose>("""{"targetAt":"2026-12-24T07:00:00Z"}""").slotDose)
    }

    @Test
    fun `beside a time of today stands what was written, then what the server says, then the plan`() {
        fun amount(row: MedicationIntake, isNamedAbove: Boolean = false) = MedicationDetailDoseActions.amount(row, medication, isNamedAbove, berlin)
        val half = """"slotDose":{"dose":"5 mg","units":null,"unit":null,"differs":true,"ambiguous":false}"""
        assertEquals("5 mg", amount(row(half)))
        assertEquals("another one than above", "5 mg", amount(row(half), isNamedAbove = true))
        assertEquals("written", "7 mg", amount(row(""""slotDose":null,"doseTaken":"7 mg"""", "taken"), isNamedAbove = true))
        assertNull("the one that stands above", amount(row(""""slotDose":null,"doseTaken":"10 mg"""", "taken"), isNamedAbove = true))
        assertNull("nothing written: nobody knows", amount(row(""""slotDose":null""", "taken")))
        assertNull("marked here since", amount(row(half).copy(status = IntakeStatus.taken)))
        assertNull(amount(row(""""slotDose":null""")))
        assertEquals("an older server", "10 mg", amount(row("")))
        assertNull(amount(row(""), isNamedAbove = true))
    }
}
