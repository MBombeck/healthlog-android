package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.screens.mood.MoodFreeTextTagRules.InsertResult
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Test

/** Transferred from HealthLogTests/Screens/MoodScreenStateTests.swift. The entries of the store are in `MoodStoreTodayCountTests`; the test notification comes with the settings. */
class MoodScreenStateTests : WellbeingTest() {
    /** As on iOS a level that does not exist reads as the nearest one. */
    private val scores = listOf(-99, 0, 1, 2, 3, 4, 5, 99)

    @Test
    fun scoreLabelMapping() = assertEquals(listOf("Awful", "Awful", "Awful", "Bad", "OK", "Good", "Great", "Great"), scores.map(MoodCopy::scoreLabel))

    @Test
    fun iconNameMapping() = assertEquals(listOf("Mood1", "Mood1", "Mood1", "Mood2", "Mood3", "Mood4", "Mood5", "Mood5"), scores.map(MoodCopy::iconName))

    /** What is spoken names the middle, so nobody hears it as good. */
    @Test
    fun accessibilityLabelMapping() =
        assertEquals(listOf("Very bad", "Very bad", "Very bad", "Bad", "Neutral", "Good", "Very good", "Very good"), scores.map(MoodCopy::accessibilityLabel))

    private fun entry(fields: String) = hlJson.decodeFromString<MoodEntry>("""{"id":"n1","mood":"GUT","moodLoggedAt":"2026-11-14T22:13:20.000Z",$fields}""")

    @Test
    fun moodEntryNoteRoundTrip() {
        val original = entry(""""tags":["Sport","Schlaf"],"note":"Heute war gut."""")
        val decoded = hlJson.decodeFromString<MoodEntry>(hlJson.encodeToString(MoodEntry.serializer(), original))
        assertEquals(original, decoded)
        assertEquals("Heute war gut.", decoded.note)
        assertEquals(listOf("Sport", "Schlaf"), decoded.tags)
    }

    /** A server before 1.4.30 kept the note among the tags. */
    @Test
    fun moodEntryLegacyNoteMigration() {
        val legacy = entry(""""tags":["Sport","note:Alte Notiz","Schlaf"]""")
        assertEquals("Alte Notiz", legacy.note)
        assertEquals(listOf("Sport", "Schlaf"), legacy.tags)
    }

    @Test
    fun manualTagsTrimAndDedupe() {
        val (first, tags) = MoodFreeTextTagRules.insert("  Familie  ", listOf("Reisen"))
        assertEquals(InsertResult.inserted, first)
        assertEquals(InsertResult.duplicate to listOf("Reisen", "Familie"), MoodFreeTextTagRules.insert(" reisen ", tags))
    }

    @Test
    fun manualTagLimits() {
        val nearlyFull = List(MoodFreeTextTagRules.maximumCount - 1) { "Tag $it" }
        val (last, full) = MoodFreeTextTagRules.insert("x".repeat(50), nearlyFull)
        assertEquals(InsertResult.inserted, last)
        assertEquals(InsertResult.tooMany to full, MoodFreeTextTagRules.insert("one too many", full))
        assertEquals(20, full.size)
        assertEquals(InsertResult.empty to emptyList<String>(), MoodFreeTextTagRules.insert("", emptyList()))
        assertEquals(InsertResult.tooLong to emptyList<String>(), MoodFreeTextTagRules.insert("x".repeat(51), emptyList()))
    }
}
