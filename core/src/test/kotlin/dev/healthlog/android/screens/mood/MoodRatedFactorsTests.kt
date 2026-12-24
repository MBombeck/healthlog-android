package dev.healthlog.android.screens.mood

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodEntryPatch
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.MoodTagKind
import dev.healthlog.android.models.RatedFactorInput
import dev.healthlog.android.util.hlJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Screens/MoodRatedFactorsTests.swift. */
class MoodRatedFactorsTests {
    private fun tag(json: String): MoodTagDTO = hlJson.decodeFromString(json)

    private fun factor(key: String, scaleMax: Int = 5, inverse: Boolean = false) =
        MoodTagDTO(key = key, labelKey = "k", icon = null, kind = MoodTagKind.rated, scaleMin = 1, scaleMax = scaleMax, inverse = inverse)

    private fun sent(ratedFactors: List<RatedFactorInput>?) = hlJson.encodeToString(MoodEntryPatch.of(score = 4, ratedFactors = ratedFactors))

    @Test
    fun legacyTagDecodesAsBinary() {
        val tag = tag("""{ "key": "happy", "labelKey": "mood.tag.happy", "icon": "Smile" }""")
        assertEquals(MoodTagKind.binary, tag.kind)
        assertFalse(tag.isRated)
        assertEquals(1..5, tag.scaleMin..tag.scaleMax)
        assertFalse(tag.inverse)
    }

    @Test
    fun ratedFactorDecodes() {
        val stress = tag("""{ "key": "factor_stress", "labelKey": "mood.tag.factorStress", "icon": "Zap", "kind": "RATED", "scaleMin": 1, "scaleMax": 5, "inverse": true }""")
        assertTrue(stress.isRated)
        assertTrue(stress.inverse)
        val conflict = tag("""{ "key": "factor_conflict", "labelKey": "mood.tag.factorConflict", "icon": "Swords", "kind": "RATED", "scaleMin": 1, "scaleMax": 2, "inverse": true }""")
        assertEquals(1..2, conflict.scaleMin..conflict.scaleMax)
    }

    @Test
    fun patchSendsOnlyRatedFactorsThereAre() {
        assertFalse("ratedFactors" in sent(null))
        assertFalse("ratedFactors" in sent(emptyList()))
        assertTrue(""""ratedFactors":[{"key":"factor_work","rating":4}]""" in sent(listOf(RatedFactorInput(key = "factor_work", rating = 4))))
    }

    @Test
    fun theRightEndIsTheGoodOne() {
        val work = MoodRatedFactorScale(factor = factor("factor_work"))
        assertEquals(listOf(1, 3, 5), listOf(0.0, 0.5, 1.0).map { work.rating(forPosition = it, twoState = false) })
        val sadness = MoodRatedFactorScale(factor = factor("factor_sadness", inverse = true))
        assertEquals(listOf(5, 1), listOf(0.0, 1.0).map { sadness.rating(forPosition = it, twoState = false) })
        assertEquals(listOf(1.0, 0.0), listOf(work.position(forRating = 5), work.position(forRating = 1)))
        assertEquals(listOf(1.0, 0.0), listOf(sadness.position(forRating = 1), sadness.position(forRating = 5)))
    }

    @Test
    fun twoStateSnaps() {
        val conflict = MoodRatedFactorScale(factor = factor("factor_conflict", scaleMax = 2, inverse = true))
        assertEquals(listOf(1, 1, 2, 2), listOf(1.0, 0.51, 0.49, 0.0).map { conflict.rating(forPosition = it, twoState = true) })
    }

    @Test
    fun mappingClamps() {
        val scale = MoodRatedFactorScale(factor = factor("factor", scaleMax = 2))
        assertEquals(listOf(2, 1), listOf(2.0, -1.0).map { scale.rating(forPosition = it, twoState = false) })
    }

    @Test
    fun moodEntryDecodesRatedFactors() {
        val entry = hlJson.decodeFromString<MoodEntry>(
            """{ "id": "m1", "mood": "GUT", "tags": [], "tagKeys": ["family"], "moodLoggedAt": "2026-06-05T08:00:00Z", "source": "MANUAL",
                "ratedFactors": [ { "key": "factor_work", "rating": 2 }, { "key": "factor_sadness", "rating": 5 } ] }""",
        )
        assertEquals(listOf("factor_work" to 2, "factor_sadness" to 5), entry.ratedFactors.map { it.key to it.rating })
        assertEquals(listOf("family"), entry.tagKeys)
        val older = hlJson.decodeFromString<MoodEntry>("""{ "id": "m2", "mood": "OKAY", "tags": [], "tagKeys": [], "moodLoggedAt": "2026-06-05T08:00:00Z" }""")
        assertTrue(older.ratedFactors.isEmpty())
    }

    @Test
    fun qualityFollowsTheDirection() {
        val work = factor("factor_work")
        assertEquals(listOf(MoodRatedQuality.bad, MoodRatedQuality.mid, MoodRatedQuality.good), listOf(1, 3, 5).map { MoodRatedQuality.resolve(rating = it, factor = work) })
        val sadness = factor("factor_sadness", inverse = true)
        assertEquals(listOf(MoodRatedQuality.bad, MoodRatedQuality.good), listOf(5, 1).map { MoodRatedQuality.resolve(rating = it, factor = sadness) })
    }
}
