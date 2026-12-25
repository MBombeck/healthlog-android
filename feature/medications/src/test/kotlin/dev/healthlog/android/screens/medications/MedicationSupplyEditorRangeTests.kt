package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLError
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a container may hold, and what the sheet does with the answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationSupplyEditorRangeTests {
    @get:Rule
    val words = AppWords()

    @Test
    fun `a container holds at least one unit, a correction may reach zero`() {
        assertEquals(1.0..1000.0, MedicationSupplyEditorSheet.unitsRange(isEditing = false))
        assertEquals(0.0..1000.0, MedicationSupplyEditorSheet.unitsRange(isEditing = true))
        assertTrue(MedicationSupplyEditorSheet.canSave(1.0) && !MedicationSupplyEditorSheet.canSave(null))
    }

    @Test
    fun `a refusal comes back to the sheet, a queued write does not`() = runTest {
        val refusal = HLError.Server(422, "validation", "nope")
        assertEquals(refusal, MedicationSupplyEditorSheet.writeOutcome { throw refusal })
        assertNotNull(MedicationSupplyEditorSheet.writeOutcome { throw HLError.Server(403, null, "managed") })
        assertNull(MedicationSupplyEditorSheet.writeOutcome { throw HLError.Offline })
        assertNull(MedicationSupplyEditorSheet.writeOutcome {})
    }

    @Test
    fun `a correction names only what changed`() {
        val opened = Instant.parse("2027-01-15T08:00:00Z")
        val later = opened.plusSeconds(86_400 * 30)
        fun patch(units: Double = 20.0, has: Boolean = true, expiry: Instant = opened) = MedicationSupplyEditorSheet.correctionPatch(units, 20.0, has, expiry, true, opened)
        assertNull(patch())
        assertEquals(null to RecordPatchField.Set(later), patch(expiry = later)?.let { it.unitsRemaining to it.printedExpiry })
        assertEquals(12.0 to RecordPatchField.Unchanged, patch(units = 12.0)?.let { it.unitsRemaining to it.printedExpiry })
        assertEquals(RecordPatchField.Clear, patch(has = false)?.printedExpiry)
        assertFalse(patch(units = 12.0) == patch(units = 13.0))
    }
}
