package dev.healthlog.android.stores

import dev.healthlog.android.models.AIAccountBlock
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIRefusal
import dev.healthlog.android.models.AIUnavailableReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From `AICapabilityGateTests.swift`, without the assistants on the phone, of which there are none here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AICapabilityGateTests {
    private val open = AICapabilityState(available = true, reason = null, onDeviceAllowed = true)

    private fun closed(reason: AIUnavailableReason, onDevice: Boolean = false) =
        AICapabilityState(available = false, reason = reason, onDeviceAllowed = onDevice)

    /** Everything open but for [differing]. */
    private fun block(vararg differing: Pair<AICapabilityKey, AICapabilityState>) =
        AIAccountBlock(capabilities = AICapabilityKey.entries.associateWith { open } + differing)

    @Test
    fun `a server without the block restricts nothing`() {
        val gate = AICapabilityGate()
        assertFalse(gate.reportsCapabilities)
        for (key in AICapabilityKey.entries) assertTrue("$key", gate.isAvailable(key) && gate.allowsOnDevice(key) && gate.offersEntryPoint(key))
    }

    @Test
    fun `the server decides, by the reason it gives`() {
        val shut = Triple(false, false, false)
        val phoneOnly = Triple(false, true, true)
        val expected = mapOf(
            open to Triple(true, true, true),
            closed(AIUnavailableReason.operatorDisabled) to shut,
            closed(AIUnavailableReason.notPermittedForRecord) to shut,
            closed(AIUnavailableReason.moduleDisabled) to shut,
            closed(AIUnavailableReason.userDisabled) to shut,
            closed(AIUnavailableReason.checkFailed) to shut,
            closed(AIUnavailableReason.noProvider, onDevice = true) to phoneOnly,
            closed(AIUnavailableReason.consentRequired, onDevice = true) to phoneOnly,
        )
        for ((state, wanted) in expected) {
            val gate = AICapabilityGate(block(AICapabilityKey.coach to state))
            assertEquals(
                "${state.reason}", wanted,
                Triple(gate.isAvailable(AICapabilityKey.coach), gate.allowsOnDevice(AICapabilityKey.coach), gate.offersEntryPoint(AICapabilityKey.coach)),
            )
            assertTrue("the others are untouched", gate.isAvailable(AICapabilityKey.briefing))
        }
    }

    @Test
    fun `available with a reason beside it is not available`() =
        assertFalse(AICapabilityState(available = true, reason = AIUnavailableReason.operatorDisabled, onDeviceAllowed = true).isAvailable)

    @Test
    fun `the reader outside of the pages says the same at once`() {
        val gate = AICapabilityGate()
        assertTrue(gate.reader.allowsOnDevice(AICapabilityKey.briefing))
        gate.apply(block(AICapabilityKey.briefing to closed(AIUnavailableReason.operatorDisabled)))
        assertFalse(gate.reader.allowsOnDevice(AICapabilityKey.briefing))
        assertTrue(gate.reader.isAvailable(AICapabilityKey.coach))
        gate.clearOnLogout()
        assertTrue(gate.reader.allowsOnDevice(AICapabilityKey.briefing))
    }

    @Test
    fun `the block of an account goes with the account`() {
        val gate = AICapabilityGate(block(AICapabilityKey.coach to closed(AIUnavailableReason.operatorDisabled)))
        ModuleGate().apply { aiCapabilityGate = gate }.clearOnLogout()
        assertFalse(gate.reportsCapabilities)
        assertTrue(gate.offersEntryPoint(AICapabilityKey.coach))
    }

    @Test
    fun `a refusal closes its capability until the account is read again`() {
        val gate = AICapabilityGate(block())
        gate.applyRefusal(
            AIRefusal(errorCode = "assistant.disabled.coach", capability = AICapabilityKey.coach, reason = AIUnavailableReason.operatorDisabled),
        )
        assertFalse(gate.offersEntryPoint(AICapabilityKey.coach))
        assertFalse(gate.reader.allowsOnDevice(AICapabilityKey.coach))
        assertTrue(gate.isAvailable(AICapabilityKey.briefing))
        gate.apply(block())
        assertTrue(gate.offersEntryPoint(AICapabilityKey.coach))
    }

    /** An older server names only the switch of its operator. */
    @Test
    fun `a refusal without a capability closes all the switch covers`() {
        val gate = AICapabilityGate()
        gate.applyRefusal(AIRefusal(errorCode = "assistant.disabled.briefing"))
        assertEquals(listOf(AICapabilityKey.briefing, AICapabilityKey.periodNarrative), AICapabilityKey.entries.filter { !gate.isAvailable(it) })
        assertFalse(gate.reader.allowsOnDevice(AICapabilityKey.briefing))
        assertTrue(gate.reader.allowsOnDevice(AICapabilityKey.coach))
    }

    @Test
    fun `no provider closes the way over the server alone`() {
        val gate = AICapabilityGate(block())
        gate.applyRefusal(AIRefusal(errorCode = "ai.provider.none", capability = AICapabilityKey.documentAi, httpStatus = 422))
        assertFalse(gate.isAvailable(AICapabilityKey.documentAi))
        assertTrue(gate.allowsOnDevice(AICapabilityKey.documentAi))
    }
}
