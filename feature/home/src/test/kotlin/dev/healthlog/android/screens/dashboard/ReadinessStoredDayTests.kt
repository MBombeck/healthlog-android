package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.stores.IntegrationRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** A source that has gone quiet leads to its own page. The readiness of a stored day belongs to the page of the scores. */
class ReadinessStoredDayTests : RuleTest() {
    @Test
    fun `sync reconnect goes to the source its href names, else to the list`() {
        fun route(href: String?, intent: String = "sync.reconnect") = TodayHeroActionRoute.resolve(intent, href)
        val oura = TodayHeroActionRoute.Integration(IntegrationRoute.oura)
        assertEquals(oura, route("/settings/integrations#oura"))
        assertEquals(oura, route("/settings/integrations#oura", intent = "sync.open"))
        assertEquals(TodayHeroActionRoute.AppleHealthSettings, route("/settings/integrations#apple-health"))
        for (href in listOf("/settings/integrations#fitbit", "/settings/integrations", "/settings/integrations#", null)) assertEquals(TodayHeroActionRoute.Integrations, route(href))
    }

    @Test
    fun `the two rows about a sync differ by their status and their button, not by the intent`() {
        val (broken, quiet) = HomeDFixtures.digestOf(
            """{"generatedAt":"2026-11-26T07:00:00Z","phase":"final","sleepPending":false,"score":{"value":70,"band":"green","delta":null},"topSignal":null,"briefingLead":"x","line":"x","worthALook":[
              {"kind":"sync_issue","title":"Withings needs a reconnect","status":"warning","actions":[{"labelKey":"daily.action.reconnect","intent":"sync.reconnect","href":"/settings/integrations"}]},
              {"kind":"sync_issue","title":"Oura has been quiet","status":"info","actions":[{"labelKey":"daily.action.openSource","intent":"sync.reconnect","href":"/settings/integrations#oura"}]}]}""",
        ).worthALook
        assertEquals("warning" to "info", broken.status to quiet.status)
        assertEquals(broken.actions.single().intent, quiet.actions.single().intent)
        val labels = listOf(broken, quiet).map { TodayHeroCopy.actionLabel(it.actions.single().labelKey) } + TodayHeroCopy.actionLabel(TodayHeroCopy.fallbackActionKey)
        assertEquals(3, labels.toSet().size)
        assertFalse(quiet.actions.single().labelKey in labels)
    }
}
