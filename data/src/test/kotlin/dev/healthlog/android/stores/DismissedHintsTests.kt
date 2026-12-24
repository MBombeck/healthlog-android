package dev.healthlog.android.stores

import dev.healthlog.android.models.AuthMeDismissedHints
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.DismissedHints
import dev.healthlog.android.models.DismissedHintsPatch
import dev.healthlog.android.repositories.DismissedHintsTransport
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `DismissedHintsTests.swift`: the hints an account has closed, the rules of the list and what happens without a network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DismissedHintsTests {
    private val consent = DismissedHint(DismissedHint.Family.aiConsentRequest)

    private fun member(family: DismissedHint.Family, member: String): DismissedHint? = DismissedHint.of(family, member = member)

    // MARK: - The rules

    @Test
    fun families() = assertEquals(
        setOf("timeline-readiness", "ai-setup", "ai-consent-request", "correlation-seasonal", "i18n-banner", "getting-started", "labs-changes"),
        DismissedHint.Family.entries.map { it.rawValue }.toSet(),
    )

    @Test
    fun ids() {
        assertEquals("ai-consent-request", consent.id)
        assertEquals("i18n-banner.fr", member(DismissedHint.Family.i18nBanner, "fr")?.id)
        assertEquals("getting-started.extra:visit", member(DismissedHint.Family.gettingStarted, "extra:visit")?.id)
        for (refused in listOf("", "fr.ca", "fränkisch", "a".repeat(65))) assertNull(refused, member(DismissedHint.Family.i18nBanner, refused))
    }

    @Test
    fun closedRule() {
        val french = checkNotNull(member(DismissedHint.Family.i18nBanner, "fr"))
        assertTrue(DismissedHints.isDismissed(french, `in` = listOf("i18n-banner.fr")))
        assertTrue(DismissedHints.isDismissed(french, `in` = listOf("i18n-banner")))
        assertFalse(DismissedHints.isDismissed(french, `in` = listOf("i18n-banner.de", "ai-setup")))
        val started = DismissedHint(DismissedHint.Family.gettingStarted)
        assertFalse(DismissedHints.isDismissed(started, `in` = listOf("getting-started-x", "getting-started.profile")))
        assertFalse(DismissedHints.isDismissed(consent, `in` = emptyList()))
    }

    @Test
    fun nextList() {
        val current = listOf("getting-started", "getting-started.profile", "getting-started-x", "ai-setup")
        assertEquals(listOf("getting-started-x", "ai-setup"), DismissedHints.next(current, restore = listOf("getting-started")))
        assertEquals(listOf("ai-setup", "i18n-banner.fr"), DismissedHints.next(listOf("ai-setup"), dismiss = listOf("ai-setup", "i18n-banner.fr")))
        val capped = DismissedHints.next((0 until 205).map { "getting-started.r$it" })
        assertEquals(DismissedHints.maximum to "getting-started.r204", capped.size to capped.last())
    }

    // MARK: - The wire

    @Test
    fun decodesAuthMe() {
        fun read(json: String) = decodeJSON<AuthMeDismissedHints>(json.encodeToByteArray()).dismissedHints
        assertEquals(listOf("ai-setup", "i18n-banner.fr"), read("""{"id":"u","dismissedHints":["ai-setup","i18n-banner.fr"]}"""))
        assertNull("a server before 1.50", read("""{"id":"u"}"""))
        assertNull(read("""{"dismissedHints":"all"}"""))
    }

    @Test
    fun patchBody() {
        assertEquals("""{"dismiss":["ai-setup"]}""", encodeJSON(DismissedHintsPatch.of(listOf("ai-setup"), emptyList())).decodeToString())
        assertEquals("""{"dismiss":["a"],"restore":["b"]}""", encodeJSON(DismissedHintsPatch.of(listOf("a"), listOf("b"))).decodeToString())
    }

    // MARK: - The store

    /** The server, which can fail. */
    private class Transport(var server: List<String> = emptyList()) : DismissedHintsTransport {
        var failure: HLError? = null
        var readsFail = true

        /** null is a read, else what was to be closed and brought back. */
        val calls = mutableListOf<Pair<List<String>, List<String>>?>()

        override suspend fun list(): List<String>? {
            calls.add(null)
            failure?.let { if (readsFail) throw it }
            return server
        }

        override suspend fun change(dismiss: List<String>, restore: List<String>): List<String> {
            calls += dismiss to restore
            failure?.let { throw it }
            server = DismissedHints.next(server, dismiss = dismiss, restore = restore)
            return server
        }
    }

    private val defaults = InMemoryUserDefaults()

    private fun makeStore(transport: Transport, open: Boolean = true, user: String? = "u1") =
        DismissedHintsStore(transport, userID = { user }, isOpen = { open }, defaults = defaults)

    @Test
    fun withoutKey() = runBlocking {
        val transport = Transport(listOf("ai-consent-request"))
        val store = makeStore(transport, open = false)
        assertFalse(store.isAvailable)
        store.refresh()
        store.dismiss(consent)
        assertFalse(store.isDismissed(consent))
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun closedElsewhere() = runBlocking {
        val store = makeStore(Transport(listOf("ai-consent-request", "i18n-banner")))
        assertFalse(store.isDismissed(consent))
        store.refresh()
        assertTrue(store.isDismissed(consent))
        assertTrue(store.isDismissed(checkNotNull(member(DismissedHint.Family.i18nBanner, "ko"))))
        assertFalse(store.isDismissed(DismissedHint(DismissedHint.Family.aiSetup)))
    }

    @Test
    fun dismissOnline() = runBlocking {
        val transport = Transport(listOf("ai-setup"))
        val store = makeStore(transport)
        store.dismiss(consent)
        assertTrue(store.isDismissed(consent))
        assertEquals(DismissedHintsStore.Snapshot(server = listOf("ai-setup", "ai-consent-request")), store.snapshot)
        store.dismiss(consent)
        assertEquals("written once", listOf(listOf("ai-consent-request") to emptyList<String>()), transport.calls)
    }

    @Test
    fun dismissOffline() = runBlocking {
        val transport = Transport().apply { failure = HLError.Offline }
        val store = makeStore(transport)
        store.dismiss(consent)
        assertTrue(store.isDismissed(consent))
        assertEquals(listOf("ai-consent-request"), store.snapshot.dismiss)
        val again = makeStore(transport)
        assertTrue(again.isDismissed(consent))
        again.refresh()
        assertEquals(listOf("ai-consent-request"), again.snapshot.dismiss)
        transport.failure = null
        again.refresh()
        assertEquals(DismissedHintsStore.Snapshot(server = listOf("ai-consent-request")), again.snapshot)
        assertTrue(again.isDismissed(consent))
    }

    /** Refused for good: closed on this phone and never sent again. */
    @Test
    fun refused() = runBlocking {
        val transport = Transport().apply {
            failure = HLError.Server(422, code = "validation_error", message = "unknown hint id")
            readsFail = false
        }
        val store = makeStore(transport)
        store.dismiss(consent)
        assertEquals(DismissedHintsStore.Snapshot(localOnly = listOf("ai-consent-request")), store.snapshot)
        store.refresh()
        store.refresh()
        assertEquals(1, transport.calls.count { it != null })
        assertTrue(store.isDismissed(consent))
    }

    @Test
    fun refusalRule() {
        for (status in listOf(422, 413)) assertTrue(DismissedHintsStore.isRefusedForGood(HLError.Server(status, code = null, message = "")))
        val again = listOf(HLError.Server(500, code = null, message = ""), HLError.Offline, HLError.RateLimited(retryAfter = 5.0), HLError.Unauthorized)
        for (error in again) assertFalse("$error", DismissedHintsStore.isRefusedForGood(error))
    }

    @Test
    fun restores() = runBlocking {
        val transport = Transport(listOf("ai-consent-request"))
        val store = makeStore(transport)
        store.refresh()
        store.restore(consent)
        assertFalse(store.isDismissed(consent))
        assertEquals(emptyList<String>() to listOf("ai-consent-request"), transport.calls.last())
        assertEquals(DismissedHintsStore.Snapshot(), store.snapshot)
        // Closed and brought back without a network: there is nothing to tell.
        transport.failure = HLError.Offline
        store.dismiss(consent)
        val before = transport.calls.size
        store.restore(consent)
        assertFalse(store.isDismissed(consent))
        assertEquals(DismissedHintsStore.Snapshot(), store.snapshot)
        assertEquals(before, transport.calls.size)
    }

    @Test
    fun perAccount() = runBlocking {
        val transport = Transport()
        val first = makeStore(transport)
        first.dismiss(consent)
        assertFalse(makeStore(Transport(), user = "u2").isDismissed(consent))
        first.clearOnLogout()
        assertEquals(DismissedHintsStore.Snapshot(), first.snapshot)
        assertTrue(makeStore(transport).isDismissed(consent))
        assertFalse(makeStore(transport, user = null).isDismissed(consent))
    }

    @Test
    fun updatePath() {
        val store = makeStore(Transport())
        assertFalse(store.isDismissed(consent))
        assertEquals(emptyList<String>(), store.effectiveList)
    }
}
