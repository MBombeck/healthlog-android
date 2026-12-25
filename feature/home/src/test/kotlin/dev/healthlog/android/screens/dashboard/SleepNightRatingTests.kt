package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveFailure
import dev.healthlog.android.models.SleepRatingSaveOutcome
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question about last night on the start page. The faces on the page of the sleep belong to that page. */
class SleepNightRatingTests : RuleTest() {
    private val key = "daily.asks\nsleep.night-rating"
    private val ask = HomeDFixtures.asks(
        """[{"kind":"sleep_rating","tier":"due","itemKey":"sleep_rating:2026-12-13","title":"Last night","body":"6 h 25 min","subject":null,
          "actions":[{"labelKey":"daily.action.rate","intent":"sleep.rate"},{"labelKey":"daily.action.later","intent":"ask.later:ask-later:2026-12-13:sleep_rating:2026-12-13"}],"learnMore":null}]""",
    ).single()

    @Test
    fun `rate opens the faces, later puts the question away as usual`() {
        val (rate, later) = ask.actions
        assertEquals(DailyAsk.Kind.sleepRating, ask.kindToken)
        assertEquals(TodayAskRoute.RateSleep, TodayAskRoute.resolve(rate, ask.kind))
        assertFalse(TodayAskRoute.RateSleep.takesRowAway)
        assertEquals(TodayAskRoute.Later("ask-later:2026-12-13:sleep_rating:2026-12-13"), TodayAskRoute.resolve(later, ask.kind))
        assertFalse(TodayAsksPresentation.label(rate) == "daily.action.rate")
    }

    @Test
    fun `the night is the one the question names, else today in the zone of the profile`() {
        assertEquals("2026-12-13", TodayAskRoute.sleepRatingDay(ask))
        assertEquals("2026-11-30", TodayAskRoute.sleepRatingDay(ask.copy(itemKey = "sleep_rating:x", actions = emptyList()), now, berlin))
    }

    @Test
    fun `a tap saves the night and takes the question off, a refusal leaves it and says why`() = runBlocking {
        val saved = mutableListOf<Pair<String, SleepRatingLevel>>()
        var settled = 0
        val failure = SleepRatingAsk.rate(ask, SleepRatingLevel.poor, save = { day, level ->
            saved += day to level
            SleepRatingSaveOutcome.created
        }, settled = { settled++ })
        assertNull(failure)
        assertEquals(1, settled)
        assertEquals(listOf("2026-12-13" to SleepRatingLevel.poor), saved)
        val refused = SleepRatingAsk.rate(ask, SleepRatingLevel.poor, save = { _, _ -> throw HLError.Server(422, "sleep.rating.future_night", "") }, settled = { settled++ })
        assertEquals(SleepRatingSaveFailure.futureNight to 1, refused to settled)
    }

    @Test
    fun `without its key the question is neither offered nor named`() {
        for (keys in listOf(null, "daily.asks", "daily.asks\ndashboard.hero-item-kinds-declared")) {
            assertFalse(HeroItemKind.sleepRating in TodayHomeD.offeredAskKinds(keys))
            assertFalse("sleep_rating" in HeroItemKind.declaredHeaderValue(keys))
        }
        assertEquals(HeroItemKind.sleepRating, TodayHomeD.offeredAskKinds(key).last())
        assertTrue(HeroItemKind.declaredHeaderValue(key).endsWith("feature_offer,sleep_rating"))
    }
}
