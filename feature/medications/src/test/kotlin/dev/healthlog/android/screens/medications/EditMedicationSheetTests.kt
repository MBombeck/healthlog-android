package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.models.Weekday
import dev.healthlog.android.testing.AppWords
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** How the editor opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditMedicationSheetTests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `the form opens as the medication is`() {
        val medication = Medication(
            id = "m", name = "Substanz B", dose = "1.0 mg", treatmentClass = "GLP1", category = "HORMONE", dosesPerUnit = 4,
            schedule = MedicationSchedule(listOf(TimeOfDay(hour = 9, minute = 0), TimeOfDay(hour = 21, minute = 30)), weekdays = setOf(Weekday.mon)),
        )
        val state = EditMedicationFormState.from(medication)
        assertEquals(listOf(9 to 0, 21 to 30), state.times.map { it.hour to it.minute })
        assertEquals(MedicationCategoryOption.hormone to MedicationTreatmentClassOption.glp1, state.category to state.treatmentClass)
        assertEquals("4" to CadenceKind.weekdays, state.dosesPerUnitText to state.cadenceKind)
        assertEquals(listOf(8), EditMedicationFormState.from(medication.copy(schedule = MedicationSchedule(emptyList<ScheduleEntry>()))).times.map { it.hour })
    }
}
