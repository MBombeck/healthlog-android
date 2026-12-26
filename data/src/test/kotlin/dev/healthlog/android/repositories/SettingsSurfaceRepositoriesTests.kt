package dev.healthlog.android.repositories

import dev.healthlog.android.Answer
import dev.healthlog.android.stores.StoreTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** From `SettingsSurfaceRepositoriesTests.swift`: the passkeys. The status, the sync and the end of a connection: `ConnectionTests`. */
class SettingsSurfaceRepositoriesTests : StoreTest() {
    @Test
    fun `the passkeys are listed and one is deleted by its path, without a key for a second try`() = runBlocking {
        server.answer = { request ->
            if (request.method != "GET") Answer.data("{}") else Answer.data(
                """[{"id":"pk_1","name":"Phone","credentialDeviceType":"multiDevice","credentialBackedUp":true,"createdAt":"2026-05-01T10:00:00.000Z","lastUsedAt":null}]""",
            )
        }
        val repository = PasskeyRepository(world.api)
        val entry = repository.list().single()
        assertEquals("pk_1", entry.id)
        assertEquals("Phone", entry.name)
        assertNull(entry.lastUsedAt)
        repository.delete(entry.id)
        assertEquals(listOf("GET /api/auth/passkeys", "DELETE /api/auth/passkeys/pk_1"), server.asked)
        assertNull(server.requests.last().headers["Idempotency-Key"])
    }
}
