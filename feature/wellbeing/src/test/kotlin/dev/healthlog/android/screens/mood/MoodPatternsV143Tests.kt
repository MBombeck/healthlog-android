package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodPattern
import dev.healthlog.android.models.MoodRelationsResponse
import dev.healthlog.android.screens.WellbeingTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/Mood/MoodPatternsV143Tests.swift. */
class MoodPatternsV143Tests : WellbeingTest() {
    private val german = Locale.GERMANY

    private val insights = """{ "betterDays": [], "patterns": [
        { "id": "weekend", "kind": "weekend", "strength": "strong", "direction": "higher", "values": { "subject": 7.4, "comparison": 6.1, "delta": 1.3 },
          "sampleSize": { "subject": 30, "comparison": 74 } },
        { "id": "best_weekday", "kind": "best_weekday", "strength": "moderate", "direction": "higher", "values": { "subject": 7.8, "comparison": 6.4, "delta": 1.4, "weekday": 5 },
          "sampleSize": { "subject": 15, "comparison": 89 } },
        { "id": "delayed_tag:alcohol", "kind": "delayed_tag", "strength": "weak", "direction": "lower",
          "values": { "subject": 5.2, "comparison": 6.6, "delta": -1.4, "tagKey": "alcohol", "tagLabel": "Alkohol" }, "sampleSize": { "subject": 9, "comparison": 80 } },
        { "id": "lunar", "kind": "lunar_phase", "strength": "strong", "direction": "higher", "values": { "subject": 7, "comparison": 6, "delta": 1 }, "sampleSize": { "subject": 8, "comparison": 8 } },
        { "id": "broken" } ] }"""

    private fun response(json: String) = hlJson.decodeFromString<MoodRelationsResponse>(json)

    private val patterns get() = checkNotNull(response(insights).patterns)

    /** A row nobody can read is dropped alone, an unknown kind stays and gets no card. */
    @Test
    fun decodesPatterns() {
        assertEquals(listOf("weekend", "best_weekday", "delayed_tag:alcohol", "lunar"), patterns.map { it.id })
        assertEquals(5, patterns[1].values.weekday)
        assertEquals(MoodPattern.SampleSize(subject = 9, comparison = 80), patterns[2].sampleSize)
        assertEquals(MoodPattern.Kind.unknown, patterns[3].kind)
    }

    /** "None found" and "this server does not look" are two answers. */
    @Test
    fun olderAndEmpty() {
        assertNull(response("""{ "betterDays": [] }""").patterns)
        assertEquals(emptyList<MoodPattern>(), response("""{ "betterDays": [], "patterns": [] }""").patterns)
        assertNull(response("""{ "betterDays": [], "patterns": null }""").patterns)
        assertNull(response("""{ "betterDays": [], "patterns": "soon" }""").patterns)
    }

    @Test
    fun roundTrip() {
        val decoded = response(insights)
        assertEquals(decoded.patterns, response(hlJson.encodeToString(decoded)).patterns)
    }

    @Test
    fun cards() {
        val cards = MoodPatternPresentation.cards(patterns, german)
        assertEquals(listOf("weekend", "best_weekday", "delayed_tag:alcohol"), cards.map { it.id })
        assertEquals(localized("mood.patterns.days %lld %lld", 30, 74), cards[0].basedOn)
        assertEquals("${localized("mood.patterns.strength.strong")}, ${cards[0].basedOn}", cards[0].chip)
    }

    /** The two averages of the server, the weekday and the tag. Nothing is calculated. */
    @Test
    fun sentences() {
        assertEquals(localized("mood.patterns.weekendHigher %@ %@", "7,4", "6,1"), MoodPatternPresentation.sentence(patterns[0], german))
        assertTrue("Samstag" in MoodPatternPresentation.sentence(patterns[1], german).orEmpty())
        assertEquals(localized("mood.patterns.delayedTagLower %@ %@ %@", "Alkohol", "5,2", "6,6"), MoodPatternPresentation.sentence(patterns[2], german))
    }

    @Test
    fun unphrasable() {
        val values = MoodPattern.Values(subject = 6.0, comparison = 5.0, delta = 1.0)
        val size = MoodPattern.SampleSize(subject = 8, comparison = 8)
        fun pattern(kind: MoodPattern.Kind, direction: MoodPattern.Direction, values: MoodPattern.Values, strength: MoodPattern.Strength = MoodPattern.Strength.weak) =
            MoodPattern(kind.rawValue, kind, strength, direction, values, size)
        val none = pattern(MoodPattern.Kind.notes, MoodPattern.Direction.none, values)
        val lowerBest = pattern(MoodPattern.Kind.bestWeekday, MoodPattern.Direction.lower, MoodPattern.Values(subject = 5.0, comparison = 6.0, delta = -1.0, weekday = 2))
        val namelessTag = pattern(MoodPattern.Kind.delayedTag, MoodPattern.Direction.higher, values)
        assertEquals(emptyList<Any>(), MoodPatternPresentation.cards(listOf(none, lowerBest, namelessTag)))
        assertNull(MoodPatternPresentation.card(pattern(MoodPattern.Kind.notes, MoodPattern.Direction.higher, values, MoodPattern.Strength.unknown))?.strength)
        assertNull(MoodPatternPresentation.weekdayName(7, german))
        assertEquals("Montag", MoodPatternPresentation.weekdayName(0, german))
    }
}
