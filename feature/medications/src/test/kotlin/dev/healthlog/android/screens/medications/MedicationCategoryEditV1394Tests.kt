package dev.healthlog.android.screens.medications

import dev.healthlog.android.testing.AppWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A stored value this app has no row for is never written back as another. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationCategoryEditV1394Tests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `an untouched save of a category it does not know names neither category nor plan`() {
        val served = served("OPHTHALMIC")
        assertNull(EditMedicationFormState.from(served).category)
        val patch = draft(served).patch(served)
        assertTrue(patch.category == null && patch.treatmentClass == null && patch.schedules == null)
    }

    @Test
    fun `a dose unit or form it does not know stays as stored when something else is edited`() {
        for (dose in listOf("2 sachets", "1 pumps", "3 somethingNew")) {
            val served = served(dose = dose, extra = ",\"deliveryForm\":\"SACHET\"")
            val patch = draft(served).copy(note = "after breakfast").patch(served)
            assertEquals(listOf(dose, null, null), listOf(patch.dose, patch.deliveryForm, patch.unitsPerDose))
        }
    }
}
