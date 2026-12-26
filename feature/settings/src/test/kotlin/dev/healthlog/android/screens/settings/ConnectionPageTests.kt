package dev.healthlog.android.screens.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLStatusPill
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.ConnectionDetails
import dev.healthlog.android.models.ConnectionHealth
import dev.healthlog.android.models.ConnectionKeyExpiry
import dev.healthlog.android.models.ConnectionProvider
import dev.healthlog.android.models.ConnectionStage
import dev.healthlog.android.models.ConnectionStatus
import dev.healthlog.android.models.User
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val CONNECTED = """{"connected":true,"configured":true}"""
private const val EMPTY = """{"connected":false,"configured":false,"available":false}"""

/** What the page of a connection is about, and the words on it. What is sent and what the store makes of the answers: `ConnectionTests` in :data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConnectionPageTests {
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

    private fun status(json: String): ConnectionStatus = decodeJSON(json.encodeToByteArray())
    private fun stage(provider: ConnectionProvider, json: String) = ConnectionStage.of(provider, status(json))

    @Test
    fun `Withings and Google Health need an app of one's own first`() {
        for (provider in listOf(ConnectionProvider.withings, ConnectionProvider.googleHealth)) {
            val without = """{"connected":false,"configured":false}"""
            val with = """{"connected":false,"configured":true}"""
            assertEquals(ConnectionStage.needsOwnApp, stage(provider, without))
            assertEquals(ConnectionStage.signIn, stage(provider, with))
            assertTrue(status(with).hasOwnApp(with = provider) && !status(without).hasOwnApp(with = provider))
        }
    }

    /** Their `configured` means "connected" on the wire, so `available` says whether a sign-in can start. */
    @Test
    fun `Oura, Polar and Strava sign in with the app of the server where it has one`() {
        for (provider in listOf(ConnectionProvider.oura, ConnectionProvider.polar, ConnectionProvider.strava)) {
            val shared = """{"connected":false,"configured":false,"available":true,"hasOwnCredentials":false}"""
            assertEquals(ConnectionStage.signIn, stage(provider, shared))
            assertFalse(status(shared).hasOwnApp(with = provider))
            assertEquals(ConnectionStage.needsOwnApp, stage(provider, """{"connected":false,"configured":false,"available":false,"hasOwnCredentials":false}"""))
            assertEquals("a server that does not say", ConnectionStage.signIn, stage(provider, """{"connected":false}"""))
        }
    }

    @Test
    fun `a source without a sign-in shows its form until it is complete`() {
        for (provider in listOf(ConnectionProvider.garmin, ConnectionProvider.dawarich, ConnectionProvider.nightscout)) {
            assertEquals(ConnectionStage.details, stage(provider, EMPTY))
            assertFalse(ConnectionDetails().isComplete(`for` = provider))
            assertTrue(ConnectionDetails("https://a.example.org", "k").isComplete(`for` = provider))
        }
        val onlyAddress = ConnectionDetails("https://a.example.org", "  ")
        assertTrue(onlyAddress.isComplete(`for` = ConnectionProvider.nightscout))
        assertFalse(onlyAddress.isComplete(`for` = ConnectionProvider.dawarich))
        assertFalse(onlyAddress.isComplete(`for` = ConnectionProvider.garmin))
    }

    @Test
    fun `not read yet, connected, turned off`() {
        assertEquals(ConnectionStage.loading, ConnectionStage.of(ConnectionProvider.oura, null))
        assertEquals(ConnectionStage.connected, stage(ConnectionProvider.garmin, CONNECTED))
        assertEquals(ConnectionStage.retired, ConnectionStage.of(ConnectionProvider.fitbit, status(CONNECTED), isRetired = true))
    }

    @Test
    fun `the last fetch is the time of the connection, else that in its health`() {
        assertNull(status(CONNECTED).lastSync)
        val health = status(
            """{"connected":true,"health":{"state":"ok","reason":"data_arriving","action":null,"unavailable":[],"lastSuccessAt":"2026-12-20T08:00:00.000Z"}}""",
        )
        assertEquals(Instant.parse("2026-12-20T08:00:00Z"), health.lastSync)
    }

    @Test
    fun `the pill checks until read, says nothing after a failed read and follows the health`() {
        assertNull(ConnectionPill.state(ConnectionStage.loading, null, failed = true))
        assertEquals(HLStatusPill.State.Unknown(localized("Checking")), ConnectionPill.state(ConnectionStage.loading, null, failed = false))
        assertEquals(HLStatusPill.State.Connected(localized("Connected")), ConnectionPill.state(ConnectionStage.connected, null, failed = false))
        val paused = checkNotNull(status("""{"connected":true,"health":{"state":"action_required","reason":"paused_after_errors","action":"resume","unavailable":[]}}""").health)
        assertEquals(ConnectionHealthPresentation(paused).pill, ConnectionPill.state(ConnectionStage.connected, paused, failed = false))
    }

    @Test
    fun `the end of a key is said, nothing while it is unknown`() {
        val garmin = status("""{"connected":true,"keyExpiry":{"state":"expiring","expiresAt":"2026-12-28T12:00:00.000Z","daysLeft":4}}""")
        assertEquals(true, garmin.keyExpiry?.needsNewKey)
        assertFalse(checkNotNull(ConnectionScreen.keyLine(garmin.keyExpiry)).startsWith("connection.key"))
        assertNull(ConnectionScreen.keyLine(ConnectionKeyExpiry("unknown", null)))
        assertNull(ConnectionScreen.keyLine(ConnectionKeyExpiry("sleepy", Instant.EPOCH)))
        assertNull(ConnectionScreen.keyLine(null))
    }

    @Test
    fun `the validity is worded in the asked language`() {
        assertEquals("90 Tage", ConnectionDetailsForm.validityText(90, Locale.GERMANY))
        assertEquals("365 days", ConnectionDetailsForm.validityText(365, Locale.US))
    }

    @Test
    fun `the codes of the server read as one of a few causes`() {
        val causes = mapOf(
            "credentials_rejected" to ConnectionErrorText.Cause.refused, "garmin.key_refused" to ConnectionErrorText.Cause.refused,
            "dawarich.credentials_rejected" to ConnectionErrorText.Cause.refused, "connection_failed" to ConnectionErrorText.Cause.unreachable,
            "garmin.unreachable" to ConnectionErrorText.Cause.unreachable, "dawarich.unreachable" to ConnectionErrorText.Cause.unreachable,
            "timeout" to ConnectionErrorText.Cause.unreachable, "garmin.rate_limited" to ConnectionErrorText.Cause.tooSoon,
            "dawarich.invalid" to ConnectionErrorText.Cause.address, "private_origin_not_approved" to ConnectionErrorText.Cause.privateAddress,
            "url_not_public" to ConnectionErrorText.Cause.privateAddress,
        )
        for ((code, cause) in causes) assertEquals(code, cause, ConnectionErrorText.cause(of = HLError.Server(422, code, "x")))
        assertEquals(ConnectionErrorText.Cause.tooSoon, ConnectionErrorText.cause(of = HLError.RateLimited(3.0)))
        assertNull(ConnectionErrorText.cause(of = HLError.Offline))
    }

    @Test
    fun `no refusal shows the English of the server, what is no refusal keeps the sentence of the app`() {
        val english = "The server's English sentence"
        val refusals = listOf(
            422 to null, 422 to "dawarich.invalid", 502 to "timeout", 422 to "private_origin_not_approved", 422 to "dawarich.home_place_unknown",
            409 to "dawarich.not_connected", 403 to null,
        )
        for ((status, code) in refusals) {
            val text = ConnectionErrorText.sentence(`for` = HLError.Server(status, code, english), provider = ConnectionProvider.nightscout)
            assertNotEquals(english, text)
            assertFalse(text.startsWith("connection.error"))
        }
        assertEquals(HLError.Offline.userFacingDescription, ConnectionErrorText.sentence(`for` = HLError.Offline, provider = ConnectionProvider.garmin))
    }

    @Test
    fun `the account to sign in with is the user name, else the address, never the display name`() {
        fun user(username: String?, email: String?): User =
            decodeJSON("""{"id":"u","username":${username?.let { "\"$it\"" }},"email":${email?.let { "\"$it\"" }},"displayName":"Sam","createdAt":"2026-01-01T00:00:00.000Z"}""".encodeToByteArray())
        assertEquals("sam", ConnectionScreen.accountName(null, user("sam", "sam@example.org")))
        assertEquals("sam@example.org", ConnectionScreen.accountName(null, user(" ", "sam@example.org")))
        assertNull(ConnectionScreen.accountName(null, user(null, null)))
    }

    @Test
    fun `details describe themselves without their content`() {
        val text = ConnectionDetails("https://a.example.org", "abcdefghijklmnop").toString()
        assertNotNull(text)
        assertFalse("abcdefghijklmnop" in text || "a.example" in text)
    }
}
