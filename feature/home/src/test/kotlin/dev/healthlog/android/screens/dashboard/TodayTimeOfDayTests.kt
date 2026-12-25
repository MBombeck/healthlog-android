package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.TodayTimeOfDay
import dev.healthlog.android.models.TodayTimeOfDay.Opening
import dev.healthlog.android.models.settingHeroRings
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.hlJson
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The row of the scores follows the time of day, once it is released. */
class TodayTimeOfDayTests : RuleTest() {
    private val usual = listOf(HeroRingID.healthScore, HeroRingID.sleepScore, HeroRingID.readiness)
    private val night = listOf(HeroRingID.sleepScore, HeroRingID.readiness)
    private val morning = night + HeroRingID.healthScore
    private val raw = usual.map { it.rawValue }

    private fun at(hour: Int, minute: Int = 0, zone: ZoneId = berlin) = ZonedDateTime.of(2026, 12, 24, hour, minute, 0, 0, zone).toInstant()
    private fun Opening.ordered(rings: List<HeroRingID> = usual, follows: Boolean = true): List<HeroRingID> = order(rings, follows) { it }
    private fun row(hour: Int, rings: List<HeroRingID> = usual, fromToday: Set<HeroRingID> = rings.toSet()) =
        Opening().drawn(TodayTimeOfDay.lead(TodayTimeOfDay.isMorning(at(hour), Calendar(berlin)), fromToday)).ordered(rings)

    @Test
    fun `off until it is released`() {
        assertFalse(TodayTimeOfDay.isOn)
        assertEquals(usual, Opening().drawn(night).ordered(follows = TodayTimeOfDay.isOn))
    }

    @Test
    fun `the morning is five to twelve on the clock of the person`() {
        val expected = mapOf(at(0) to false, at(4, 59) to false, at(5) to true, at(11, 59) to true, at(12) to false, at(23, 59) to false)
        for ((time, isMorning) in expected) assertEquals("$time", isMorning, TodayTimeOfDay.isMorning(time, Calendar(berlin)))
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertTrue(TodayTimeOfDay.isMorning(at(7, zone = tokyo), Calendar(tokyo)))
        assertFalse(TodayTimeOfDay.isMorning(at(7, zone = tokyo), Calendar(berlin)))
    }

    @Test
    fun `the night leads in the morning, with both its values or not at all`() {
        assertEquals(morning, row(7))
        for (hour in listOf(0, 4, 12, 20)) assertEquals(usual, row(hour))
        for (some in listOf(HeroRingID.readiness, HeroRingID.sleepScore)) assertEquals(usual, row(7, fromToday = setOf(HeroRingID.healthScore, some)))
        assertEquals(listOf(HeroRingID.healthScore), row(7, listOf(HeroRingID.healthScore)))
        assertEquals(
            listOf(HeroRingID.sleepScore, HeroRingID.readiness, HeroRingID.healthScore, HeroRingID.recovery),
            Opening().drawn(night).ordered(listOf(HeroRingID.healthScore, HeroRingID.recovery, HeroRingID.readiness, HeroRingID.sleepScore)),
        )
    }

    private fun follows(chosen: List<HeroRingID>? = usual, order: List<String>? = raw, version: Int? = null, isRowChoosable: Boolean = true) = TodayTimeOfDay.ringsFollow(
        isRowChoosable, chosen, DashboardWidgetLayout(widgets = emptyList(), heroRingOrder = order, heroRingsVersion = version),
    )

    @Test
    fun `only a row nobody ordered follows`() {
        assertTrue(follows())
        assertFalse(follows(version = 2))
        assertFalse(follows(night + HeroRingID.healthScore, listOf("SLEEP_SCORE", "READINESS", "HEALTH_SCORE")))
        assertFalse(follows(usual + HeroRingID.cycle, raw + "CYCLE"))
        assertFalse(follows(order = raw.reversed()) || follows(chosen = null) || follows(order = null))
        assertTrue("a server without the choice", follows(null, order = null, isRowChoosable = false))
        val old = listOf(HeroRingID.healthScore, HeroRingID.medCompliance, HeroRingID.sleepScore)
        for (order in listOf(old.map { it.rawValue }, old.take(2).map { it.rawValue })) {
            assertTrue("the default of 1.50 is no order of the person", follows(old, order))
            assertFalse(follows(old, order, version = 2))
        }
    }

    @Test
    fun `an order stands while the page is open, and the next opening decides anew`() {
        assertEquals("past noon", morning, Opening().drawn(night).drawn(emptyList()).ordered())
        val late = Opening().drawn(emptyList()).drawn(night)
        assertEquals("a night that came late", usual, late.ordered())
        assertEquals(morning, late.left().drawn(night).ordered())
        assertEquals("from the background", morning, late.returned(night).ordered())
        assertEquals("behind another page", usual, Opening().drawn(night).left().returned(night).drawn(emptyList()).ordered())
        assertEquals("saved by hand meanwhile", usual, Opening().drawn(night).ordered(follows = false))
    }

    @Test
    fun `the mark of a saved order survives the cache and every edit`() {
        val layout = hlJson.decodeFromString<DashboardWidgetLayout>("""{"version":1,"widgets":[],"heroRingOrder":["HEALTH_SCORE"],"heroRingsVersion":2}""")
        assertEquals(2, layout.heroRingsVersion)
        assertEquals(layout, hlJson.decodeFromString<DashboardWidgetLayout>(hlJson.encodeToString(layout)))
        assertEquals(2, layout.settingHeroRings(night).heroRingsVersion)
        assertNull(hlJson.decodeFromString<DashboardWidgetLayout>("""{"version":1,"widgets":[]}""").heroRingsVersion)
    }
}
