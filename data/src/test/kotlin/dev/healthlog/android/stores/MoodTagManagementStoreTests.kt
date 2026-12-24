package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.MoodTagCatalogRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Transferred from HealthLogTests/Stores/MoodTagManagementStoreTests.swift. */
class MoodTagManagementStoreTests : WellbeingStoreTest() {
    private fun own(key: String, more: String = "") = """{"key":"$key","labelKey":null,"label":"Moved","icon":"Tag","custom":true$more}"""

    private fun catalogue(feelings: String, garden: String) = Answer.data(
        """{"categories":[{"key":"feelings","labelKey":"mood.tagCategory.feelings","icon":"Heart","custom":false,"tags":[$feelings]},
            {"key":"customcat:garden","labelKey":null,"label":"Garden","icon":"Leaf","custom":true,"tags":[$garden]}]}""",
    )

    private fun layout(tag: String) = Answer.data("""{"groupOrder":["feelings","customcat:garden"],"placements":{"feelings":["$tag"],"customcat:garden":[]}}""")

    @Test
    fun customProjectionUsesResolvedTree() = onMain {
        server.answer = {
            if (it.url.encodedPath.endsWith("/layout")) layout("custom:moved") else catalogue(own("custom:moved"), own("custom:old", ""","archived":true"""))
        }
        val store = MoodTagManagementStore(MoodTagCatalogRepository(world.api))
        store.load()
        assertEquals(listOf("custom:moved"), store.customTags.map { it.key })
        assertEquals(listOf("custom:old"), store.archivedCustomTags.map { it.key })
        assertEquals(mapOf("feelings" to listOf("custom:moved"), "customcat:garden" to emptyList()), store.visiblePlacements)
    }

    /** The tag went over, its place in the order did not: what the page shows after is read again, not guessed. */
    @Test
    fun movePartialFailureReloadsAuthoritativeState() = onMain {
        var hasMoved = false
        server.answer = {
            when {
                it.url.encodedPath.endsWith("/layout") && it.method != "GET" -> Answer(422, """{"data":null,"error":{"code":"FAILED","message":"Layout failed"}}""")
                it.url.encodedPath.endsWith("/layout") -> layout("custom:1")
                it.method == "PATCH" -> {
                    hasMoved = true
                    Answer.data(own("custom:1"))
                }
                hasMoved -> catalogue("", own("custom:1"))
                else -> catalogue(own("custom:1"), "")
            }
        }
        val store = MoodTagManagementStore(MoodTagCatalogRepository(world.api))
        store.load()
        assertFalse(store.moveTag(key = "custom:1", to = "customcat:garden"))
        assertEquals(7, server.requests.size)
        assertEquals(listOf("custom:1"), store.catalog.categories.first { it.key == "customcat:garden" }.tags.map { it.key })
        assertNotNull(store.mutationError)
    }
}
