package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.Medication
import dev.healthlog.android.repositories.MedicationCustomCategory
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The person's own categories in the choice. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationCustomCategoryTests {
    @get:Rule
    val words = AppWords()

    private val travel = MedicationCustomCategory(key = "custom:11111111-1111-4111-8111-111111111111", label = "Travel kit")
    private val hidden = MedicationCustomCategory(key = "custom:22222222-2222-4222-8222-222222222222", label = "Old", isActive = false)

    private fun pick(medication: Medication) = MedicationCategoryPick.of(EditMedicationFormState.from(medication), medication.category)
    private fun choosing(stored: String, pick: MedicationCategoryPick) =
        served(stored).let { draft(it).copy(category = pick.builtIn, unlistedCategory = pick.wire).patch(it).category }

    @Test
    fun `own categories follow the built-in ones, hidden ones are left out, a new one comes last`() {
        val without = MedicationCategoryPick.options(own = null, current = MedicationCategoryPick.other)
        assertEquals(MedicationCategoryOption.entries.size, without.size)
        val options = MedicationCategoryPick.options(own = listOf(travel, hidden), current = MedicationCategoryPick.other)
        assertTrue(MedicationCategoryPick(travel) in options && MedicationCategoryPick(hidden) !in options)
        assertEquals(MedicationCategoryPick.new, options.last())
        assertEquals(options.size, options.toSet().size)
    }

    @Test
    fun `a hidden or unknown category stays in the choice of the medication that has it`() {
        val filed = pick(served(hidden.key, extra = ",\"categoryLabel\":\"Old\""))
        assertTrue(filed in MedicationCategoryPick.options(own = listOf(travel, hidden), current = filed))
        assertEquals("Old", filed.displayName)
        val unknown = pick(served("OPHTHALMIC"))
        assertTrue(unknown in MedicationCategoryPick.options(own = null, current = unknown))
    }

    @Test
    fun `a choice is sent as its key, an untouched one not at all`() {
        for (stored in listOf("OTHER", "DIABETES", "OPHTHALMIC", "custom:x")) assertNull(stored, choosing(stored, pick(served(stored))))
        assertEquals(travel.key, choosing("DIABETES", MedicationCategoryPick(travel)))
        assertEquals(travel.key, choosing(hidden.key, MedicationCategoryPick(travel)))
        assertEquals("VITAMIN", choosing(travel.key, MedicationCategoryPick(MedicationCategoryOption.vitamin)))
        assertEquals("OTHER", choosing(travel.key, MedicationCategoryPick.other))
    }

    @Test
    fun `a new category needs a name within the limit, and a connection`() = runTest {
        assertEquals(listOf("Travel", null, null), listOf("  Travel ", "   ", "a".repeat(41)).map(MedicationCategoryPick::name))
        val model = MedicationCategoriesModel()
        assertTrue(model.isValid(MedicationCategoryPick.other) && !model.isValid(MedicationCategoryPick.new))
        model.newName = "Travel"
        assertTrue(model.isValid(MedicationCategoryPick.new))
        assertEquals(MedicationCategoryPick.other, model.resolve(MedicationCategoryPick.other, repo = null))
        assertTrue(runCatching { model.resolve(MedicationCategoryPick.new, repo = null) }.exceptionOrNull() is HLError)
    }
}
