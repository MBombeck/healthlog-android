package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.stores.WellbeingStoreTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Repositories/MoodTagCatalogTests.swift. The requests themselves are compared in `WellbeingReplayTest`. */
class MoodTagCatalogTests : WellbeingStoreTest() {
    private val catalogue = """{"categories":[
        {"key":"feelings","labelKey":"mood.tagCategory.feelings","icon":"Heart","tags":[
            {"key":"happy","labelKey":"mood.tag.happy","icon":"Smile"},{"key":"sad","labelKey":"mood.tag.sad","icon":"Frown","hidden":true}]},
        {"key":"custom","labelKey":"mood.tagCategory.custom","icon":"Tag","tags":[{"key":"custom:abc-123","labelKey":null,"icon":"Brain","custom":true,"label":"Migraine"}]}]}"""

    @Test
    fun catalogDecodes() = onMain {
        server.answer = { Answer.data(catalogue) }
        val catalog = MoodTagCatalogRepository(world.api).catalog()
        assertEquals(listOf("feelings", "custom"), catalog.categories.map { it.key })
        val happy = catalog.categories.first().tags.first()
        assertFalse(happy.custom || happy.hidden)
        assertNull(happy.label)
        assertEquals("face.smiling", MoodTagSFSymbol.symbolForTag(happy))
        assertTrue(catalog.categories.first().tags.last().hidden)
        assertFalse(catalog.containsTag("nope"))
        // A tag of one's own shows its name, never its key.
        assertEquals("Migraine", catalog.label(forTagKey = "custom:abc-123"))
    }

    @Test
    fun cacheWithinTTL() = onMain {
        var time = now
        server.answer = { Answer.data(catalogue) }
        val repo = MoodTagCatalogRepository(world.api, cacheTTL = 86_400.0, clock = { time })
        repo.catalog()
        time = now.plusSeconds(3_600)
        repo.catalog()
        assertEquals(1, server.requests.size)
        time = now.plusSeconds(86_401)
        repo.catalog()
        assertEquals(2, server.requests.size)
    }

    @Test
    fun networkFailureFallsBack() = onMain {
        server.answer = { Answer(503) }
        val catalog = MoodTagCatalogRepository(world.api).catalog()
        assertEquals(listOf("feelings", "sleep", "health", "social", "work"), catalog.categories.map { it.key })
    }

    @Test
    fun everyIconHasASymbol() {
        for (tag in MoodTagCatalogRepository.bundledFallback.categories.flatMap { it.tags }) assertNotEquals(tag.key, tag.icon, MoodTagSFSymbol.symbolForTag(tag))
        assertEquals(74, MoodTagCatalog.customIconAllowList.size)
        for (icon in MoodTagCatalog.customIconAllowList) assertNotNull(icon, MoodTagSFSymbol.symbol(forLucide = icon))
    }

    /** In the order of the catalogue, and a key it does not know is sent all the same. */
    @Test
    fun orderedSelection() {
        val catalog = MoodTagCatalogRepository.bundledFallback
        assertEquals(listOf("happy", "worked_out", "party"), catalog.orderedKeys(from = setOf("worked_out", "party", "happy")))
        assertEquals(listOf("happy", "ghost_tag"), catalog.orderedKeys(from = setOf("ghost_tag", "happy")))
    }

    @Test
    fun decodesMissingTagKeys() {
        val entry = hlJson.decodeFromString<MoodEntry>("""{"id":"old","mood":"GUT","tags":["Stress"],"moodLoggedAt":"2026-06-04T10:00:00.000Z","source":"MANUAL","note":null}""")
        assertTrue(entry.tagKeys.isEmpty())
        assertEquals(listOf("Stress"), entry.tags)
    }

    @Test
    fun createCustom422Surfaces() = onMain {
        server.answer = { Answer(422, """{"data":null,"error":{"code":"MOOD_TAG_CAP","message":"You can create up to 50 tags."}}""") }
        val failure = runCatching { MoodTagCatalogRepository(world.api).createCustom(label = "x", icon = "Tag", categoryKey = "custom") }.exceptionOrNull()
        assertTrue("$failure", failure is HLError)
    }
}
