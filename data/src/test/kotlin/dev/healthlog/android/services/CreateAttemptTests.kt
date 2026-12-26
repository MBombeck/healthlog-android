package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLError.Underlying
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** From `VisitRetryTests.swift`: the rule behind every new record's second try, without a server. */
class CreateAttemptTests {
    private class Try(val sent: MutableList<String> = mutableListOf(), val keys: MutableList<String> = mutableListOf(), var landed: Boolean = false)

    private val rows = linkedMapOf<String, String>()

    /** Saves [body] once; [failure] is how a request goes wrong. */
    private fun send(body: String, attempt: CreateAttempt<String>, failure: (String) -> HLError? = { null }): Try = runBlocking {
        val out = Try()
        try {
            attempt.send(body) { sent, key ->
                out.sent += sent
                out.keys += key.raw
                failure(sent)?.let { throw it }
            }
            out.landed = true
        } catch (_: HLError) {
        }
        out
    }

    /** Files the row unless something stands before the server. The answer may still get lost. */
    private fun answer(body: String, key: IdempotencyKey, instead: HLError? = null, lost: Boolean = false): String {
        if (instead != null) throw instead
        val row = rows.getOrPut(key.toString()) { body }
        if (lost) throw HLError.Server(status = 503, code = null, message = "")
        return row
    }

    private fun refusal(status: Int, fromElsewhere: Boolean) = HLError.Server(status = status, code = null, message = "", fromElsewhere = fromElsewhere)

    @Test
    fun `the same body goes out again under the same key`() {
        val attempt = CreateAttempt<String>()
        val first = send("a", attempt) { HLError.Network(Underlying.Timeout) }
        val second = send("a", attempt)
        assertEquals(listOf("a"), second.sent)
        assertEquals(first.keys, second.keys)
        assertEquals("a", attempt.filed)
    }

    @Test
    fun `a refused body is settled, and the next one goes out alone under a key of its own`() {
        val attempt = CreateAttempt<String>()
        val first = send("a", attempt) { HLError.Server(422, code = null, message = "") }
        val second = send("b", attempt)
        assertEquals(listOf("b"), second.sent)
        assertNotEquals(first.keys, second.keys)
        assertEquals("b", attempt.filed)
    }

    @Test
    fun `an earlier body the server now refuses was never filed, so the new one follows at once`() {
        val attempt = CreateAttempt<String>()
        val first = send("a", attempt) { HLError.Network(Underlying.ConnectionLost) }
        val second = send("b", attempt) { if (it == "a") HLError.Server(404, code = null, message = "") else null }
        assertEquals(listOf("a", "b"), second.sent)
        assertEquals(first.keys.first(), second.keys.first())
        assertNotEquals(first.keys.first(), second.keys.last())
        assertEquals("b", attempt.filed)
    }

    @Test
    fun `while nothing says whether it was filed, the first body waits`() {
        val undecided = listOf(HLError.Offline, HLError.Unauthorized, HLError.RateLimited(null), HLError.IdempotencyReplayInFlight, HLError.Server(503, code = null, message = ""), HLError.Decoding(""))
        for (error in undecided) {
            val attempt = CreateAttempt<String>()
            send("a", attempt) { HLError.Network(Underlying.Timeout) }
            val second = send("b", attempt) { error }
            assertEquals("$error", listOf("a"), second.sent)
            assertFalse(second.landed)
            assertEquals("a", attempt.unanswered)
            assertEquals(listOf("a"), send("c", attempt).sent)
            assertEquals("a", attempt.filed)
        }
    }

    @Test
    fun `a lost answer, a page of a proxy and a third tap file it once`() = runBlocking<Unit> {
        for (status in listOf(400, 404, 413, 422)) {
            rows.clear()
            val attempt = CreateAttempt<String>()
            runCatching { attempt.send("rescue") { body, key -> answer(body, key, lost = true) } }
            val first = attempt.key
            runCatching { attempt.send("rescue at five") { body, key -> answer(body, key, instead = refusal(status, fromElsewhere = true)) } }
            assertEquals("$status keeps the key", first, attempt.key)
            assertEquals("$status keeps the body nobody knows the fate of", "rescue", attempt.unanswered)
            attempt.send("rescue at five") { body, key -> answer(body, key) }
            assertEquals("$status", listOf("rescue"), rows.values.toList())
            assertEquals("the form sends the rest as a change", "rescue", attempt.filed)
        }
    }

    @Test
    fun `a refusal of the server itself frees the next body`() = runBlocking<Unit> {
        for (status in listOf(400, 404, 413, 422)) {
            val attempt = CreateAttempt<String>()
            val first = attempt.key
            runCatching { attempt.send("too long") { body, key -> answer(body, key, instead = refusal(status, fromElsewhere = false)) } }
            assertNotEquals("$status", first, attempt.key)
            assertEquals("$status", null, attempt.unanswered)
        }
    }
}
