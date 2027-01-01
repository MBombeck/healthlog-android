package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.serverKnowsTrackIntake
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The Swift suites around the form. What a form sends for which input is
// compared with the Swift code in AddMedicationSheetVectorTest.
// omitted: AddMedicationSheetPhotoPrefillTests: the photo of a package is not part of the first version

class AddMedicationSheetFormLogicTests {
    @Test
    fun coreValidHappyPath() = assertTrue(MedicationFormLogic.isValidCore(name = "Ozempic", dose = "1.0 mg"))

    @Test
    fun coreRejectsBlankName() = assertFalse(MedicationFormLogic.isValidCore(name = "   ", dose = "1 mg"))

    @Test
    fun coreRejectsLongName() = assertFalse(MedicationFormLogic.isValidCore(name = "X".repeat(101), dose = "1 mg"))

    @Test
    fun coreRejectsLongDose() = assertFalse(MedicationFormLogic.isValidCore(name = "Ozempic", dose = "1".repeat(51)))

    @Test
    fun coreRejectsBlankDose() = assertFalse(MedicationFormLogic.isValidCore(name = "Ozempic", dose = "  "))

    @Test
    fun parseDosesPerUnitInRange() =
        assertEquals(listOf(4, 100, 1000, 1), listOf("4", "100", "1000", "1").map(MedicationFormLogic::parseDosesPerUnit))

    @Test
    fun parseDosesPerUnitRejectsBad() {
        for (text in listOf("", "0", "1001", "abc", "1.5")) assertNull(text, MedicationFormLogic.parseDosesPerUnit(text))
    }

    @Test
    fun categoryWireValuesAreCanonical() = assertEquals(
        setOf(
            "BLOOD_PRESSURE", "VITAMIN", "SUPPLEMENT", "PAIN_RELIEF", "ALLERGY", "DIGESTIVE", "THYROID", "HORMONE", "SKIN", "SLEEP_AID",
            "DIABETES", "ANTIBIOTIC", "MENTAL_HEALTH", "OTHER",
        ),
        MedicationCategoryOption.entries.map { it.wireValue }.toSet(),
    )

    @Test
    fun treatmentClassWireValuesAreCanonical() =
        assertEquals(setOf("GENERIC", "GLP1"), MedicationTreatmentClassOption.entries.map { it.wireValue }.toSet())

    @Test
    fun deliveryFormWireValues() {
        assertEquals(listOf(null, "ORAL", "INJECTION", "TOPICAL", "OTHER"), MedicationDeliveryFormOption.entries.map { it.wireValue })
        assertEquals(MedicationDeliveryFormOption.injection, MedicationDeliveryFormOption.from(wire = "INJECTION"))
        assertEquals(MedicationDeliveryFormOption.unspecified, MedicationDeliveryFormOption.from(wire = null))
        assertEquals(MedicationDeliveryFormOption.unspecified, MedicationDeliveryFormOption.from(wire = "FUTURE"))
    }
}

class ScheduleTimeRowIdentityTests {
    private val times = listOf(TimeOfDay(hour = 8, minute = 0), TimeOfDay(hour = 12, minute = 0), TimeOfDay(hour = 20, minute = 0))

    @Test
    fun roundTrip() {
        val rows = ScheduleTimeRow.rows(times)
        assertEquals(3, rows.map { it.id }.toSet().size)
        assertEquals(times, ScheduleTimeRow.times(rows))
    }

    /** Through the picker's own setter: the row it was opened for, not the one that moved up. */
    @Test
    fun removeThenEditHitsRightRow() {
        val state = AddMedicationSheetState()
        state.times = ScheduleTimeRow.rows(times)
        val (a, b, c) = state.times.map { it.id }
        state.times = state.times.filter { it.id != b }
        state.times = ScheduleTimeRow.setting(state.times, c, ScheduleTimeRow.date(state.times, c).plusSeconds(90 * 60))
        assertEquals(listOf(a to TimeOfDay(hour = 8, minute = 0), c to TimeOfDay(hour = 21, minute = 30)), state.times.map { it.id to it.time })
    }
}

class MedicationTreatmentClassVisibleNameTests {
    @Test
    fun genericShowsNothing() {
        for (raw in listOf("GENERIC", "generic", "Generic")) assertNull(MedicationTreatmentClassOption.visibleName(forWireValue = raw))
    }

    @Test
    fun glp1ReadsByName() {
        for (raw in listOf("GLP1", "glp1")) assertEquals("GLP-1", MedicationTreatmentClassOption.visibleName(forWireValue = raw))
    }

    @Test
    fun unknownShowsNothing() {
        for (raw in listOf(null, "", "SGLT2", "BETA_BLOCKER", "GLP-1", " GENERIC ")) {
            assertNull(raw, MedicationTreatmentClassOption.visibleName(forWireValue = raw))
        }
    }

    @Test
    fun neverTheWireValue() {
        for (option in MedicationTreatmentClassOption.entries) {
            assertTrue(MedicationTreatmentClassOption.visibleName(forWireValue = option.wireValue) != option.wireValue)
        }
    }
}

class MedicationAddTrackIntakeTests {
    private fun list(trackIntake: Boolean?): List<Medication> {
        val field = if (trackIntake == null) "" else ""","trackIntake":$trackIntake"""
        return listOf(hlJson.decodeFromString<MedicationWireDTO>("""{"id":"m1","name":"A","dose":"1 mg","schedules":[]$field}""").toDomain())
    }

    @Test
    fun serverSupportFollowsTheServedRows() {
        assertTrue(Medication.serverKnowsTrackIntake(list(true)))
        assertTrue(Medication.serverKnowsTrackIntake(list(false)))
        assertFalse(Medication.serverKnowsTrackIntake(list(null)))
        assertFalse(Medication.serverKnowsTrackIntake(emptyList()))
    }

    @Test
    fun createNamesOnlyAnOffSwitch() {
        assertEquals(false, MedicationTrackIntakeWrite.create(switchOn = false, served = list(true)))
        assertNull(MedicationTrackIntakeWrite.create(switchOn = true, served = list(true)))
        assertNull(MedicationTrackIntakeWrite.create(switchOn = false, served = list(null)))
        assertNull(MedicationTrackIntakeWrite.create(switchOn = false, served = emptyList()))
    }
}

class MedicationEditorKeyboardTests {
    /** Type a dose, then reach for the rhythm: no keyboard stays over it, and a second touch brings none back. */
    @Test
    fun pickerOpenClearsFocus() {
        var field = MedicationEditorFocus.resolve(MedicationEditorFocus.Event.SheetSettled, from = null)
        field = MedicationEditorFocus.resolve(MedicationEditorFocus.Event.Submitted(checkNotNull(field)), from = field)
        assertEquals(MedicationEditorFocus.Field.Dose, field)
        repeat(2) {
            field = MedicationEditorFocus.resolve(MedicationEditorFocus.Event.ScheduleEditorEngaged, from = field)
            assertNull(field)
        }
    }
}
