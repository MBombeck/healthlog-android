package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.World
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.repositories.ModuleGateRepository
import dev.healthlog.android.repositories.RecordRepositoryTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** `IllnessOptInFlowTests.swift`: the journal is on unless it was switched off, and it can be switched on again from its page. */
class IllnessOptInFlowTests : RecordRepositoryTest() {
    @get:Rule
    val main = MainThread()

    private fun gate(modules: Map<String, Boolean>? = null) = ModuleGate(repo = ModuleGateRepository(World(server).api), modules = modules)

    @Test
    fun `the journal is on when the server does not name it`() = assertTrue(gate().isEnabled(ModuleKey.illness))

    @Test
    fun `the journal is off when the person switched it off`() = assertFalse(gate(mapOf("illness" to false)).isEnabled(ModuleKey.illness))

    @Test
    fun `switching on writes this one module`() = main.run {
        server.answer = { Answer.data("""{"modules":{"illness":true}}""") }
        val gate = gate(mapOf("illness" to false))
        assertTrue(gate.setEnabled(ModuleKey.illness, enabled = true))
        assertEquals("PATCH /api/auth/me/modules", server.asked.last())
        assertEquals(JsonPrimitive(true), body()["illness"])
        assertTrue(gate.isEnabled(ModuleKey.illness))
    }

    @Test
    fun `a switch the server does not take goes back`() = main.run {
        server.answer = { Answer(500, """{"data":null,"error":"boom"}""") }
        val gate = gate(mapOf("illness" to false))
        assertFalse(gate.setEnabled(ModuleKey.illness, enabled = true))
        assertFalse(gate.isEnabled(ModuleKey.illness))
    }
}
