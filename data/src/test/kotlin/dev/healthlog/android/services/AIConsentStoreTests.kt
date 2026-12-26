package dev.healthlog.android.services

import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.models.AIProviderConfig
import dev.healthlog.android.services.ai.BYOProviderID
import dev.healthlog.android.stores.AIConsentRequest
import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `AIConsentStoreTests.swift`: nothing leaves for an AI before a yes, and which choice closes which door. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AIConsentStoreTests {
    private val keychain = InMemoryKeychain()
    private val defaults = InMemoryUserDefaults()

    /** The same keychain and the same defaults: the app was started again. */
    private fun makeStore() = AIConsentStore(keychain, defaults = defaults)

    // MARK: - A no, a yes and taking it back

    @Test
    fun `a no is remembered for its provider and grants nothing`() {
        val store = makeStore()
        assertFalse(store.wasDeclined(AIProvider.openai))
        store.decline(AIProvider.openai)
        val again = makeStore()
        assertTrue(again.wasDeclined(AIProvider.openai))
        assertNotNull(again.declinedAt(AIProvider.openai))
        assertFalse(again.hasConsent(AIProvider.openai))
        assertFalse(again.wasDeclined(AIProvider.anthropic))
        assertFalse(again.wasDeclined(AIProvider.local))
    }

    @Test
    fun `a yes takes an earlier no away`() {
        val store = makeStore()
        store.decline(AIProvider.anthropic)
        store.grant(AIProvider.anthropic)
        assertTrue(store.hasConsent(AIProvider.anthropic))
        assertFalse(store.wasDeclined(AIProvider.anthropic))
    }

    @Test
    fun `taking it back leaves neither a yes nor a no`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.decline(AIProvider.anthropic)
        store.revoke(AIProvider.anthropic)
        assertFalse(store.hasConsent(AIProvider.anthropic))
        assertFalse(store.wasDeclined(AIProvider.anthropic))
    }

    @Test
    fun `one provider can be kept alone`() {
        val store = makeStore()
        for (provider in listOf(AIProvider.anthropic, AIProvider.openai, AIProvider.local)) store.grant(provider)
        store.revokeAllOthers(keep = AIProvider.openai)
        assertEquals(listOf(AIProvider.openai), AIProvider.entries.filter { it != AIProvider.unconfigured && store.hasConsent(it) })
    }

    @Test
    fun `every wish to see the question counts`() {
        val store = makeStore()
        val before = store.explicitPromptToken
        store.requestExplicitPrompt()
        store.requestExplicitPrompt()
        assertEquals(before + 2, store.explicitPromptToken)
    }

    /** A yes nobody can prove later is none. */
    @Test
    fun `a yes that cannot be stored is none`() {
        val full = object : KeychainStoring by InMemoryKeychain() {
            override fun setString(value: String, forKey: String): Unit = error("full")
        }
        val store = AIConsentStore(full, defaults = defaults)
        store.grant(AIProvider.anthropic)
        store.grantServerManaged()
        store.grantBYO(BYOProviderID.gemini)
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.isAnyProviderGranted())
        assertFalse(store.isAnyBYOKeyGranted())
    }

    @Test
    fun `without a provider there is nothing to ask and nothing to grant`() {
        val store = makeStore()
        store.decline(AIProvider.unconfigured)
        store.grant(AIProvider.unconfigured)
        assertTrue(store.hasConsent(AIProvider.unconfigured))
        assertFalse(store.wasDeclined(AIProvider.unconfigured))
        assertFalse(store.isAnyProviderGranted())
    }

    // MARK: - The one switch for the AI of the server

    @Test
    fun `the switch is off until somebody agrees, and stays on over a start`() {
        assertFalse(makeStore().isAnyProviderGranted())
        makeStore().grant(AIProvider.openai)
        val again = makeStore()
        assertTrue(again.isAnyProviderGranted())
        assertEquals(AIMode.online, again.aiMode)
        again.revoke(AIProvider.openai)
        assertFalse(again.isAnyProviderGranted())
    }

    @Test
    fun `the provider of the operator is a question of its own`() {
        val store = makeStore()
        store.declineServerManaged()
        assertTrue(store.wasServerManagedDeclined())
        store.grantServerManaged()
        assertFalse(store.wasServerManagedDeclined())
        assertEquals(AIMode.online, store.aiMode)
        assertFalse(store.hasConsent(AIProvider.anthropic))
        store.revokeServerManaged()
        assertEquals(AIMode.none, store.aiMode)
    }

    // MARK: - The choice

    @Test
    fun `a new store has no assistant`() {
        val store = makeStore()
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.isOnDeviceEnabled)
        assertFalse(store.isAnyBYOKeyGranted())
        assertEquals(0, store.revision)
    }

    /** The assistant on the phone answers no question about health, so choosing it is choosing none. */
    @Test
    fun `the assistant on the phone is none, and stops what left before`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.setMode(AIMode.onDevice, activeProvider = AIProvider.anthropic)
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.isOnDeviceEnabled)
        assertFalse(store.isAnyProviderGranted())
    }

    @Test
    fun `online asks first and is true only after the yes`() {
        val store = makeStore()
        val before = store.explicitPromptToken
        store.setMode(AIMode.online, activeProvider = AIProvider.anthropic)
        assertEquals(before + 1, store.explicitPromptToken)
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.isOnlineIntentPending)
        store.grant(AIProvider.anthropic)
        assertEquals(AIMode.online, store.aiMode)
    }

    @Test
    fun `none closes everything`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.setMode(AIMode.none, activeProvider = AIProvider.anthropic)
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.isAnyProviderGranted())
    }

    @Test
    fun `a switch left on by an older app is put down with a word about it`() {
        makeStore().setOnDeviceEnabled(true)
        val again = makeStore()
        assertEquals(AIMode.none, again.aiMode)
        assertFalse(again.isOnDeviceEnabled)
        assertTrue(again.showsOnDeviceRetiredNotice)
    }

    @Test
    fun `online without a provider waits, over a start as well, until a yes or another choice`() {
        makeStore().setMode(AIMode.online, activeProvider = AIProvider.unconfigured)
        val store = makeStore()
        assertTrue(store.isOnlineIntentPending)
        assertEquals(AIMode.none, store.aiMode)
        store.grant(AIProvider.anthropic)
        assertFalse(store.isOnlineIntentPending)
        assertEquals(AIMode.online, store.aiMode)
        for (other in listOf(AIMode.onDevice, AIMode.none)) {
            store.setMode(AIMode.online, activeProvider = AIProvider.unconfigured)
            assertTrue(store.isOnlineIntentPending)
            store.setMode(other, activeProvider = AIProvider.unconfigured)
            assertFalse("$other", store.isOnlineIntentPending)
        }
    }

    // MARK: - A key of one's own

    @Test
    fun `a key of one's own closes the way over the server`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.grantServerManaged()
        store.setOnDeviceEnabled(true)
        store.grantBYO(BYOProviderID.openAI)
        assertEquals(AIMode.byoKey, store.aiMode)
        assertFalse(store.isAnyProviderGranted())
        assertFalse(store.isOnDeviceEnabled)
        store.grantBYO(BYOProviderID.anthropic)
        assertEquals("one at a time", listOf(BYOProviderID.anthropic), BYOProviderID.entries.filter { store.hasBYOConsent(it) })
        assertEquals("and over a start", AIMode.byoKey, makeStore().aiMode)
        store.revokeAllBYO()
        assertEquals(AIMode.none, store.aiMode)
    }

    @Test
    fun `every other choice takes the key back`() {
        for (other in listOf(AIMode.onDevice, AIMode.none, AIMode.online)) {
            val store = makeStore()
            store.grantBYO(BYOProviderID.gemini)
            assertEquals(AIMode.byoKey, store.aiMode)
            store.setMode(other, activeProvider = AIProvider.anthropic)
            assertFalse("$other", store.isAnyBYOKeyGranted())
        }
    }

    @Test
    fun `to choose an own key breaks nothing until the key is there`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.setMode(AIMode.byoKey, activeProvider = AIProvider.anthropic)
        assertTrue(store.isBYOKeyIntentPending)
        assertEquals(AIMode.online, store.aiMode)
        store.grantBYO(BYOProviderID.openAI)
        assertFalse(store.isBYOKeyIntentPending)
        assertEquals(AIMode.byoKey, store.aiMode)
    }

    /** Keychain and defaults tell nobody that they changed. The counter does. */
    @Test
    fun `whatever changes the choice moves the counter`() {
        val store = makeStore()
        val changes = listOf<Pair<String, (AIConsentStore) -> Unit>>(
            "on the phone" to { it.setOnDeviceEnabled(true) },
            "online waits" to { it.setOnlineIntentPending(true) },
            "a key waits" to { it.setBYOKeyIntentPending(true) },
            "a yes" to { it.grant(AIProvider.anthropic) },
            "taken back" to { it.revoke(AIProvider.anthropic) },
            "a key" to { it.grantBYO(BYOProviderID.gemini) },
            "the key taken back" to { it.revokeBYO(BYOProviderID.gemini) },
            "a no" to { it.decline(AIProvider.anthropic) },
        )
        for ((name, change) in changes) {
            val before = store.revision
            change(store)
            assertTrue(name, store.revision > before)
        }
    }

    @Test
    fun `nobody is asked by the app before a page with an AI was open`() {
        val config = AIProviderConfig(provider = "ANTHROPIC", hasAnthropicKey = true)
        val store = makeStore()
        assertNull(AIConsentRequest.pending(config, store, honourDecline = true))
        assertNotNull("asked for in the settings", AIConsentRequest.pending(config, store, honourDecline = false))
        store.noteAIPage()
        assertNotNull(AIConsentRequest.pending(config, store, honourDecline = true))
        store.clearOnLogout()
        assertNull("the next account", AIConsentRequest.pending(config, store, honourDecline = true))
    }

    @Test
    fun `the next account is asked anew`() {
        val store = makeStore()
        store.grant(AIProvider.anthropic)
        store.grantServerManaged()
        store.clearOnLogout()
        assertEquals(AIMode.none, store.aiMode)
        assertFalse(store.hasConsent(AIProvider.anthropic))
        store.grantBYO(BYOProviderID.gemini)
        store.clearOnLogout()
        assertEquals(AIMode.none, makeStore().aiMode)
    }
}
