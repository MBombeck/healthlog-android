package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.stores.DailyDigestStore
import dev.healthlog.android.stores.IntegrationRoute
import dev.healthlog.android.util.url
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card of the asks and the row of the scores: what comes over the wire, where each action leads, and what a failed "later" does. */
class HomeDTests : RuleTest() {
    // MARK: - Decoding

    @Test
    fun `the asks come as delivered and in the order of the server`() {
        val digest = HomeDFixtures.digest(HomeDFixtures.asksJSON)
        assertEquals(listOf("dose_window", "coach_checkin", "preventive_care", "upcoming_visit", "sync_issue"), digest.asks.map { it.kind })
        val dose = digest.asks.first()
        assertEquals(listOf("safety", "dose_window:med-1:2026-11-27T07:00:00.000Z", "Ramipril is overdue", "5 mg, planned for 08:00.", "Ramipril"), listOf(dose.tier, dose.itemKey, dose.title, dose.body, dose.subject))
        assertEquals("dose.log" to "dose.snooze:med-1", dose.primaryAction?.intent to dose.secondaryAction?.intent)
        assertNull(dose.learnMore)
        assertEquals(DailyAsk.LearnMore("daily.action.learnMore", "https://docs.healthlog.dev/push-relay"), HomeDFixtures.asks(HomeDFixtures.adminAsksJSON).first().learnMore)
        assertEquals(listOf("milestone"), digest.worthALook.map { it.kind })
        assertEquals(digest.asks.map { it.itemKey }, TodayAsksPresentation.ids(digest.asks))
    }

    @Test
    fun `no field is no ask, and a row nobody can read is left out`() {
        assertTrue(HomeDFixtures.digest(null).asks.isEmpty())
        assertTrue(HomeDFixtures.digest("null").asks.isEmpty())
        val asks = HomeDFixtures.digest(
            """[{"kind":"dose_window","tier":"due","title":"No key"},{"kind":"future_kind","tier":"due","itemKey":"future_kind:1","title":"New","body":null,"subject":null,"actions":[],"learnMore":null}]""",
        ).asks
        assertEquals(listOf("future_kind:1"), asks.map { it.itemKey })
        assertNull(asks.single().kindToken)
    }

    @Test
    fun `the scores carry their ring, their line and their page`() {
        val morning = HomeDFixtures.morning()
        assertEquals(DailyMorning.Ring(64, "yellow", fresh = true, asOfDay = "2026-11-27"), morning.scores?.sleep?.ring)
        assertEquals("6 h 05 min asleep" to "/insights/scores/sleep", morning.scores?.sleep?.line to morning.scores?.sleep?.href)
        assertNull(morning.scores?.readiness?.ring?.shownScore)
    }

    @Test
    fun `only the key of the server puts the asks up`() {
        assertFalse(TodayHomeD.isOn("day.dose-offset\ndaily.morning"))
        assertFalse(TodayHomeD.isOn(null))
        assertFalse(TodayHomeD.isOn(""))
        assertTrue(TodayHomeD.isOn("daily.morning\ndaily.asks"))
        assertFalse(TodayHomeD.showsComplianceCard(homeD = true))
        assertTrue(TodayHomeD.showsComplianceCard(homeD = false))
    }

    // MARK: - Routes

    @Test
    fun `each action of the contract has its way`() {
        val asks = HomeDFixtures.asks(HomeDFixtures.asksJSON) + HomeDFixtures.asks(HomeDFixtures.adminAsksJSON)
        fun later(key: String) = TodayAskRoute.Later("ask-later:2026-11-27:$key")
        val expected = mapOf(
            "dose_window" to listOf(TodayAskRoute.TakeDose, TodayAskRoute.SnoozeDose("med-1")),
            "coach_checkin" to listOf(TodayAskRoute.Navigate(TodayHeroActionRoute.Coach), later("coach_checkin:plan-7")),
            "preventive_care" to listOf(TodayAskRoute.Navigate(TodayHeroActionRoute.CheckupFrontDoor), later("preventive_care:waist")),
            "upcoming_visit" to listOf(TodayAskRoute.Navigate(TodayHeroActionRoute.Visit("v-9")), later("upcoming_visit:v-9")),
            "sync_issue" to listOf(TodayAskRoute.Navigate(TodayHeroActionRoute.Integration(checkNotNull(IntegrationRoute.of("withings")))), later("sync_issue:withings")),
            "push_relay" to listOf(TodayAskRoute.RelayYes, TodayAskRoute.RelayNo),
            "server_setup" to listOf(TodayAskRoute.Web("/onboarding/server"), TodayAskRoute.NoticeLater),
        )
        assertEquals(expected, asks.associate { ask -> ask.kind to ask.actions.map { TodayAskRoute.resolve(it) } })
    }

    @Test
    fun `an intent nobody knows does nothing without a page, and a prefix alone is no action`() {
        fun route(intent: String, href: String? = null) = TodayAskRoute.resolve(DailyPriorityItem.Action("daily.action.open", intent, href))
        for (intent in listOf("future.intent", "dose.snooze:", "ask.later:", "admin.setup.open")) assertEquals(TodayAskRoute.None, route(intent))
        assertEquals(TodayAskRoute.None, route("admin.setup.open", "https://elsewhere.example"))
        assertEquals(TodayAskRoute.Navigate(TodayHeroActionRoute.Insights("weight")), route("future.intent", "/insights/weight"))
    }

    /** A dose of days ago has no row in the list of the day, and only a row can wait. */
    @Test
    fun `a dose that cannot wait is asked for without a later`() {
        val asks = HomeDFixtures.asks(HomeDFixtures.asksJSON)
        val dose = asks.first { it.kind == "dose_window" }
        assertEquals(dose, TodayAskRoute.offered(dose) { it == "med-1" })
        val bare = TodayAskRoute.offered(dose) { false }
        assertEquals(dose.primaryAction to null, bare.primaryAction to bare.secondaryAction)
        assertNull(TodayAskRoute.laterAction(bare))
        for (other in asks - dose) assertEquals(other, TodayAskRoute.offered(other) { false })
    }

    @Test
    fun `a pull runs the later of the row, and a consent has none`() {
        for (ask in HomeDFixtures.asks(HomeDFixtures.asksJSON)) {
            val later = checkNotNull(TodayAskRoute.laterAction(ask)) { ask.kind }
            assertEquals(ask.secondaryAction, later)
            assertTrue(TodayAskRoute.resolve(later).takesRowAway)
        }
        for (ask in HomeDFixtures.asks(HomeDFixtures.adminAsksJSON)) assertNull(ask.kind, TodayAskRoute.laterAction(ask))
        assertNull(TodayAskRoute.laterAction(HomeDFixtures.asks(HomeDFixtures.asksJSON)[2].let { it.copy(actions = it.actions.take(1)) }))
    }

    @Test
    fun `only an answer takes the row away`() {
        assertTrue(TodayAskRoute.SnoozeDose("m").takesRowAway)
        assertTrue(TodayAskRoute.Later("k").takesRowAway)
        val staying = listOf(TodayAskRoute.RelayNo, TodayAskRoute.NoticeLater, TodayAskRoute.TakeDose, TodayAskRoute.RelayYes, TodayAskRoute.Navigate(TodayHeroActionRoute.Coach), TodayAskRoute.Web("/onboarding/server"))
        assertTrue(staying.none { it.takesRowAway })
        val asks = HomeDFixtures.asks(HomeDFixtures.asksJSON)
        assertEquals(listOf(true, false, false, false, false), asks.map { TodayAsksPresentation.isSafety(it) })
    }

    @Test
    fun `every label has a short verb, and a key nobody knows never shows`() {
        val keys = listOf("logDose", "later", "open", "reconnectShort", "answer", "setUp", "learnMore").map { "daily.action.$it" } + listOf("admin.pushRelay.question.yes", "admin.pushRelay.question.no")
        for (key in keys + "daily.action.future") {
            val label = TodayAsksPresentation.label(DailyPriorityItem.Action(key, "x", null))
            assertTrue(key, label.isNotEmpty() && label != key)
        }
    }

    @Test
    fun `a page of the server opens under its address, a whole address as it is, nothing else`() {
        val server = url("https://health.example.org")
        assertEquals("https://health.example.org/onboarding/server", TodayAsksPresentation.webURL("/onboarding/server", server))
        assertEquals("https://health.example.org/admin", TodayAsksPresentation.webURL(TodayAskRoute.adminPath, server))
        assertEquals("https://docs.healthlog.dev/push-relay", TodayAsksPresentation.webURL("https://docs.healthlog.dev/push-relay", server))
        assertNull(TodayAsksPresentation.webURL("/admin", null))
        assertNull(TodayAsksPresentation.webURL("javascript:alert(1)", server))
    }

    // MARK: - Later

    private val checkup = "preventive_care:waist"
    private val later = "ask-later:2026-11-30:preventive_care:waist"

    private fun withStore(test: suspend (HomeWorld, DailyDigestStore) -> Unit) = runBlocking {
        val world = HomeWorld()
        val store = world.container.overview.dailyDigestStore
        store.load()
        assertEquals(listOf("dose_window", "sleep_rating", "preventive_care", "sync_issue"), store.shownAsks.map { it.kind })
        test(world, store)
    }

    private fun HomeWorld.digestReads() = asked.count { it.path.startsWith("/api/daily/digest") && it.method == "GET" }

    @Test
    fun `later is told to the server, then its list stands`() = withStore { world, store ->
        val reads = world.digestReads()
        assertTrue(store.askLater(itemKey = checkup, dismissKey = later))
        assertTrue(world.asked.any { it.path == "/api/daily/digest/dismiss" && later in it.body })
        assertEquals(reads + 1, world.digestReads())
        assertEquals(listOf("dose_window", "sleep_rating", "sync_issue"), store.shownAsks.map { it.kind })
        assertTrue(store.heldAskKeys.isEmpty())
    }

    @Test
    fun `a later that failed brings the row back in its place and reads nothing`() = withStore { world, store ->
        val before = store.shownAsks
        val reads = world.digestReads()
        world.writeStatus = 500
        assertFalse(store.askLater(itemKey = checkup, dismissKey = later))
        assertEquals(before, store.shownAsks)
        assertTrue(store.heldAskKeys.isEmpty())
        assertEquals(reads, world.digestReads())
    }

    @Test
    fun `the row is gone while its write runs, and back when it failed`() = withStore { _, store ->
        val key = store.shownAsks.first().itemKey
        var meanwhile = emptyList<String>()
        assertFalse(
            store.settleAsk(itemKey = key) {
                meanwhile = store.shownAsks.map { it.itemKey }
                false
            },
        )
        assertFalse(key in meanwhile)
        assertEquals(key, store.shownAsks.first().itemKey)
        // Through, and the list of the read after it stands: nothing is hidden on the phone alone.
        assertTrue(store.settleAsk(itemKey = key) { true })
        assertEquals(4, store.shownAsks.size)
    }

    @Test
    fun `coming back from an ask reads once, coming back from nothing does not`() = withStore { world, store ->
        val reads = world.digestReads()
        store.reloadIfAskWasOpened()
        assertEquals(reads, world.digestReads())
        store.noteAskOpened()
        store.reloadIfAskWasOpened()
        store.reloadIfAskWasOpened()
        assertEquals(reads + 1, world.digestReads())
    }

    /** From `AskFeatureOfferTests` and `NewNamesForOlderAppsTests`: every read of the digest names what this app can show. */
    @Test
    fun `the digest is asked for with the kinds this app can show`() {
        assertEquals(
            listOf("dose_window", "preventive_care", "upcoming_visit", "coach_checkin", "sync_issue", "feature_offer", "sleep_rating"),
            TodayHomeD.optionalAskKinds.map { it.rawValue },
        )
        assertFalse(HeroItemKind.sleepRating in TodayHomeD.offeredAskKinds("daily.asks"))
        assertTrue(HeroItemKind.sleepRating in TodayHomeD.offeredAskKinds("daily.asks\nsleep.night-rating"))
    }
}
