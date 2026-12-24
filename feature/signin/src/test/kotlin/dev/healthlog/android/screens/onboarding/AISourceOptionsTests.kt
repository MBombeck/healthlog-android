package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.AISourceCardState
import dev.healthlog.android.designsystem.AISourceOption
import dev.healthlog.android.designsystem.AISourceOptions
import dev.healthlog.android.services.AIMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which assistants can be chosen, and which one the setup chooses up front. */
class AISourceOptionsTests {
    private val options = AISourceOptions.offered()

    @Test
    fun `none, the one of the server and a key of one's own, in this order`() {
        assertEquals(listOf(AIMode.none, AIMode.online, AIMode.byoKey), options.map { it.mode })
        assertTrue(options.all { it.isAvailable })
    }

    @Test
    fun `without a provider on the server its card says so and leads to the settings`() {
        assertEquals(AISourceCardState.Available, AISourceOptions.externalAICardState(hasServerProvider = true))
        val missing = AISourceOptions.externalAICardState(hasServerProvider = false) as AISourceCardState.DisabledWithReason
        assertTrue(missing.reason.isNotEmpty() && missing.recovery != null)
    }

    @Test
    fun `the one of the server is chosen up front only when there is one`() {
        assertTrue(AISourceStep.shouldDefaultToOnline(providerConfigured = true, options = options))
        assertFalse(AISourceStep.shouldDefaultToOnline(providerConfigured = false, options = options))
    }

    @Test
    fun `a card that cannot be chosen is never chosen up front`() {
        val offline = listOf(
            AISourceOption(AIMode.none, AISourceCardState.Available),
            AISourceOption(AIMode.online, AISourceCardState.DisabledWithReason(reason = "Server offline", recovery = null)),
        )
        assertFalse(AISourceStep.shouldDefaultToOnline(providerConfigured = true, options = offline))
        assertFalse(AISourceStep.shouldDefaultToOnline(providerConfigured = true, options = offline.take(1)))
    }

    @Test
    fun `an earlier choice wins, then the server, then none`() {
        assertEquals(AIMode.byoKey, AISourceStep.initialSelection(AIMode.byoKey, providerConfigured = true, options = options))
        assertEquals(AIMode.online, AISourceStep.initialSelection(AIMode.none, providerConfigured = true, options = options))
        assertEquals(AIMode.none, AISourceStep.initialSelection(AIMode.none, providerConfigured = false, options = options))
    }
}

// omitted: onDeviceAvailable, onDeviceHiddenPermanent, onDeviceDisabledAIOff, onDeviceDisabledModelNotReady: no assistant answers on the phone itself
