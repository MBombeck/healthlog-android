package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.repositories.CategoryAssignmentMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rows of the page follow the categories of the server. A text is its key here. */
class HealthKitPermissionGroupTests {
    private val map = CategoryAssignmentMap.bundledFallback
    private val rows = HealthKitPermissionGroup.onboardingDefaults

    @Test
    fun `every row stands in a category there is`() {
        val known = map.categories.map { it.id }
        for (row in rows) assertTrue(row.id, row.categoryId in known)
    }

    @Test
    fun `the rows come in the order of the categories`() {
        val order = map.orderedCategories.map { it.id }
        val places = HealthKitPermissionGroup.ordered(by = map).map { order.indexOf(it.categoryId) }
        assertEquals(places.sorted(), places)
    }

    @Test
    fun `within one category the order of the page stays`() {
        assertEquals(rows.filter { it.categoryId == "vitals" }, HealthKitPermissionGroup.ordered(by = map).filter { it.categoryId == "vitals" })
    }

    @Test
    fun `a category the server does not know comes last`() {
        val vitalsAlone = CategoryAssignmentMap(version = 1, categories = map.categories.filter { it.id == "vitals" }, assignments = emptyMap())
        val ordered = HealthKitPermissionGroup.ordered(by = vitalsAlone).map { it.categoryId }
        assertTrue(ordered.lastIndexOf("vitals") < ordered.indexOfFirst { it != "vitals" })
    }

    @Test
    fun `no row is lost and none is there twice`() {
        val ordered = HealthKitPermissionGroup.ordered(by = map)
        assertEquals(rows.map { it.id }.toSet(), ordered.map { it.id }.toSet())
        assertEquals(rows.size, ordered.size)
    }

    @Test
    fun `the vital signs come first and the metabolism last`() {
        val ordered = HealthKitPermissionGroup.ordered(by = map).map { it.categoryId }
        assertEquals(listOf("vitals", "metabolic"), listOf(ordered.first(), ordered.last()))
    }
}
