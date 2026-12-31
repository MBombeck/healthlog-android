package dev.healthlog.android.screens.dashboard

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.dashboard.AnstehendeEinnahmenSheet.HLTrailingTint
import dev.healthlog.android.screens.dashboard.AnstehendeEinnahmenSheet.TrailingPresentation
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.localized
import dev.healthlog.android.widgetshared.MedicationDosePhase
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The doses of today: which stand on the sheet, in which order, and what their sign says. Monday, 30 November, 10:41. */
class AnstehendeEinnahmenSheetTests : RuleTest() {
    private fun at(hour: Int, day: Int = 30): Instant = LocalDateTime.of(2026, 11, day, hour, 0).atZone(berlin).toInstant()

    private fun medication(active: Boolean = true, overdueAt: Instant? = null, flagged: Boolean = overdueAt != null) =
        Medication(id = "m1", name = "Ramipril", dose = "5 mg", schedule = MedicationSchedule(times = emptyList()), active = active, nextDueAt = overdueAt, nextDueOverdue = flagged)

    private fun intake(id: String, scheduledAt: Instant, status: IntakeStatus = IntakeStatus.pending) =
        MedicationIntake(id = id, medicationId = "m1", scheduledAt = scheduledAt, takenAt = scheduledAt.takeIf { status == IntakeStatus.taken }, status = status)

    private fun snapshot(vararg intakes: MedicationIntake, medication: Medication = medication()) =
        AnstehendeEinnahmenSheet.makeSnapshot(intakes.toList(), listOf(medication), now, Calendar(berlin), serverDoseState = false)

    private val AnstehendeEinnahmenSheet.Snapshot.ids get() = rows.map { it.id }

    @Test
    fun `only today and only what is still taken stands there`() {
        assertEquals(0 to 0, snapshot().let { it.totalCount to it.pendingCount })
        assertEquals(listOf("today"), snapshot(intake("yesterday", at(8, day = 29)), intake("today", at(8)), intake("tomorrow", at(8, day = 30).plusSeconds(86_400))).ids)
        assertTrue(snapshot(intake("a", at(8)), medication = medication(active = false)).rows.isEmpty())
    }

    /** Today's list knows nothing of a weekly dose from last week; the medication names it. */
    @Test
    fun `a dose that has been due for days stands first, with its day`() {
        val since = at(8, day = 26)
        val sheet = AnstehendeEinnahmenSheet.makeSnapshot(
            listOf(intake("today", at(18))), listOf(medication(overdueAt = since)), now, Calendar(berlin), serverDoseState = false, earlier = listOf(intake("since", since)),
        )
        assertEquals(listOf("since", "today"), sheet.ids)
        assertTrue(sheet.rows.first().isOverdue)
        assertEquals("${HLDateFormat.dayMonth(since, relativeTo = now, calendar = Calendar(berlin))}, ${sheet.rows.first().scheduledLabel.substringAfterLast(", ")}", sheet.rows.first().scheduledLabel)
        assertFalse(", " in sheet.rows.last().scheduledLabel)
    }

    @Test
    fun `the overdue first, then those to come, then the settled ones`() {
        val sheet = snapshot(intake("upcoming", at(18)), intake("overdue", at(8)), intake("taken", at(9), IntakeStatus.taken), intake("passed", at(10)), medication = medication(overdueAt = at(8)))
        assertEquals(listOf("overdue", "passed", "upcoming", "taken"), sheet.ids)
        assertEquals("the mark is for the slot it names", listOf("overdue"), sheet.rows.filter { it.isOverdue }.map { it.id })
        assertEquals(localized("dashboard.intakesSheet.subtitle.count", 3, 4), sheet.subtitle)
    }

    @Test
    fun `overdue is the word of the server, never a look at the clock`() {
        assertFalse(snapshot(intake("a", at(8))).rows.single().isOverdue)
        assertFalse("a mark without a time claims nothing", snapshot(intake("a", at(8)), medication = medication(flagged = true)).rows.single().isOverdue)
        assertFalse(snapshot(intake("a", at(8), IntakeStatus.taken), medication = medication(overdueAt = at(8))).rows.single().isOverdue)
        val day = listOf(intake("a", at(8)), intake("b", at(18)), intake("c", at(9), IntakeStatus.taken))
        assertEquals(1, AnstehendeEinnahmenSheet.overdueCount(day, listOf(medication(overdueAt = at(8))), now, Calendar(berlin)))
    }

    @Test
    fun `a dose taken ahead of its time reads as one to come`() {
        val sheet = snapshot(intake("morning", at(8), IntakeStatus.taken), intake("evening", at(19), IntakeStatus.taken))
        assertEquals(listOf("evening" to true, "morning" to false), sheet.rows.map { it.id to it.isFutureTaken })
        val look = TrailingPresentation.resolve(IntakeStatus.taken, isFutureScheduled = true)
        assertEquals(Triple("circle", HLTrailingTint.tertiary, "med.dose.state.pending"), Triple(look.symbolName, look.tint, look.accessibilityLabelKey))
        assertFalse(look.isActionable)
    }

    @Test
    fun `every state has its sign, its colour and its words`() {
        fun sign(status: IntakeStatus, late: Boolean = false, overdue: Boolean = false) =
            TrailingPresentation.resolve(status, takenLate = late, isOverdue = overdue).let { Triple(it.symbolName, it.tint, it.accessibilityLabelKey) }
        assertEquals(Triple("circle", HLTrailingTint.tertiary, "dashboard.intakesSheet.action.markTaken"), sign(IntakeStatus.pending))
        assertEquals(Triple("circle", HLTrailingTint.statusWarn, "dashboard.intakesSheet.action.markTaken"), sign(IntakeStatus.pending, overdue = true))
        assertEquals("only the reminder moved", sign(IntakeStatus.pending), sign(IntakeStatus.snoozed))
        assertEquals(Triple("checkmark.circle.fill", HLTrailingTint.statusOK, "med.dose.state.taken"), sign(IntakeStatus.taken))
        assertEquals(Triple("checkmark.circle.fill", HLTrailingTint.statusWarn, "med.dose.state.taken_late"), sign(IntakeStatus.taken, late = true))
        assertEquals(Triple("forward.end", HLTrailingTint.secondary, "med.dose.state.skipped"), sign(IntakeStatus.skipped))
        assertEquals(Triple("exclamationmark.triangle", HLTrailingTint.statusBad, "med.dose.state.missed"), sign(IntakeStatus.missed))
        assertEquals(Triple("questionmark.circle", HLTrailingTint.tertiary, "dashboard.intakesSheet.status.unknown"), sign(IntakeStatus.unknown))
    }

    /** From `IntakeRow.detail`: an overdue dose says so in its line and turns amber there. */
    @Test
    fun `what warns in the line is written in the colour that warns`() {
        fun colored(status: IntakeStatus, late: Boolean = false, overdue: Boolean = false): List<Pair<String, Color>> {
            val row = AnstehendeEinnahmenSheet.SheetRow(intake("a", at(8), status), medication(), "08:00", isOverdue = overdue, isFutureTaken = false)
            val line = AnstehendeEinnahmenSheet.detail(row, TrailingPresentation.resolve(status, takenLate = late, isOverdue = overdue))
            return line.spanStyles.map { line.text.substring(it.start, it.end) to it.item.color }
        }
        assertEquals(listOf("08:00" to HLColor.statusWarn, MedicationDosePhase.overdue.title to HLColor.statusWarn), colored(IntakeStatus.pending, overdue = true))
        assertEquals(listOf(MedicationDosePhase.takenLate.title to HLColor.statusWarn), colored(IntakeStatus.taken, late = true))
        assertEquals(emptyList<Pair<String, Color>>(), colored(IntakeStatus.pending) + colored(IntakeStatus.taken))
    }

    @Test
    fun `a colour is never the only sign`() {
        val flags = listOf(false, true)
        val all = IntakeStatus.entries.flatMap { status ->
            flags.flatMap { late -> flags.flatMap { future -> flags.map { TrailingPresentation.resolve(status, isFutureScheduled = future, takenLate = late, isOverdue = it) } } }
        }
        for (one in all) for (other in all) {
            if (one.tint != other.tint) assertTrue("$one and $other", one.symbolName != other.symbolName || one.word?.title != other.word?.title)
        }
        assertEquals(MedicationDosePhase.overdue, TrailingPresentation.resolve(IntakeStatus.pending, isOverdue = true).word)
        assertEquals(MedicationDosePhase.takenLate, TrailingPresentation.resolve(IntakeStatus.taken, takenLate = true).word)
    }

    @Test
    fun `only a dose still to take can be marked`() =
        assertEquals(setOf(IntakeStatus.pending, IntakeStatus.snoozed), IntakeStatus.entries.filter { TrailingPresentation.resolve(it).isActionable }.toSet())
}
