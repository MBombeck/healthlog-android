package dev.healthlog.android.screens.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionStatus
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.localized
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** From `ConnectionHealthContractTests.swift`: the judgement of the server and its words. The routes to resume: `ConnectionTests` in :data. */
@RunWith(RobolectricTestRunner::class)
class ConnectionHealthContractTests {
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue

    @Before
    fun speak() {
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
    }

    @After
    fun fallSilent() {
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
    }

    private fun health(json: String): ConnectionHealth = decodeJSON(json.encodeToByteArray())
    private fun shown(state: ConnectionHealth.State, reason: ConnectionHealth.Reason) = ConnectionHealthPresentation(ConnectionHealth(state, reason))

    @Test
    fun `the whole answer is read, the diagnostics are ignored`() {
        val health = health(
            """{"state":"action_required","reason":"reauth_required","since":"2026-10-15T06:15:00.000Z","action":"reconnect","unavailable":[{"item":"vo2Max","cause":"permission"}],
            "lastSuccessAt":"2026-10-14T06:15:00.000Z","lastDataAt":"2026-10-14T05:00:00.000Z","diagnostics":{"ledgerState":"parked","failingLegs":["token_refresh"],"recentCalls":[]}}""",
        )
        assertEquals(ConnectionHealth.State.actionRequired, health.state)
        assertEquals(ConnectionHealth.Reason.reauthRequired, health.reason)
        assertEquals(ConnectionHealth.Action.reconnect, health.action)
        assertEquals(listOf(ConnectionHealth.Unavailable("vo2Max", "permission")), health.unavailable)
        for (moment in listOf(health.since, health.lastSuccessAt, health.lastDataAt)) assertNotNull(moment)
        assertTrue(health.needsReconnect)
    }

    @Test
    fun `words this version does not know are unknown, never a failure`() {
        val health = health("""{"state":"on_fire","reason":"solar_flare","action":"pray","unavailable":[{"item":"spo2"}]}""")
        assertEquals(ConnectionHealth.State.unknown, health.state)
        assertEquals(ConnectionHealth.Reason.unknown, health.reason)
        assertNull(health.action)
        assertEquals(listOf("spo2"), health.unavailable.map { it.item })
    }

    @Test
    fun `a judgement nobody can read is none, the status still counts`() {
        val status: ConnectionStatus = decodeJSON("""{"connected":true,"health":"broken"}""".encodeToByteArray())
        assertTrue(status.connected)
        assertNull(status.health)
    }

    @Test
    fun `working, delayed and signed out are three pills, and only a healthy one says nothing more`() {
        val working = shown(ConnectionHealth.State.ok, ConnectionHealth.Reason.dataArriving)
        val delayed = shown(ConnectionHealth.State.degraded, ConnectionHealth.Reason.syncStalled)
        val signedOut = shown(ConnectionHealth.State.actionRequired, ConnectionHealth.Reason.reauthRequired)
        assertTrue(working.pill is HLStatusPill.State.Connected)
        assertTrue(delayed.pill is HLStatusPill.State.Warning)
        assertTrue(signedOut.pill is HLStatusPill.State.Error)
        assertFalse(working.showsDetail)
        assertTrue(delayed.showsDetail)
        val unknown = shown(ConnectionHealth.State.unknown, ConnectionHealth.Reason.unknown)
        assertTrue("neutral, never red", unknown.pill is HLStatusPill.State.Unknown)
        assertFalse(unknown.needsAttention)
    }

    @Test
    fun `every reason has a sentence of its own`() {
        val reasons = ConnectionHealth.Reason.entries
        val sentences = reasons.map { shown(ConnectionHealth.State.degraded, it).sentence }
        assertEquals(reasons.size, sentences.toSet().size)
        assertFalse(sentences.any { it.startsWith("integration.") })
        for (action in ConnectionHealth.Action.entries) ConnectionHealthPresentation.actionTitleKey(action).let { assertFalse(it, localized(it) == it) }
    }

    @Test
    fun `what is withheld is listed, an empty list says nothing`() {
        assertNull(shown(ConnectionHealth.State.ok, ConnectionHealth.Reason.dataArriving).unavailableLine)
        val some = ConnectionHealth(ConnectionHealth.State.limited, ConnectionHealth.Reason.planLimited, unavailable = listOf(ConnectionHealth.Unavailable("spo2", "plan")))
        assertTrue(checkNotNull(ConnectionHealthPresentation(some).unavailableLine).contains("spo2"))
    }
}
