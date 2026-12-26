package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** A new record whose answer is lost, behind a server that keeps one row for each key. */
class CreateAttemptTests {
    private val rows = linkedMapOf<String, String>()

    /** Files the row unless something stands before the server. The answer may still get lost. */
    private fun answer(body: String, key: IdempotencyKey, instead: HLError? = null, lost: Boolean = false): String {
        if (instead != null) throw instead
        val row = rows.getOrPut(key.toString()) { body }
        if (lost) throw HLError.Server(status = 503, code = null, message = "")
        return row
    }

    private fun refusal(status: Int, fromElsewhere: Boolean) = HLError.Server(status = status, code = null, message = "", fromElsewhere = fromElsewhere)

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
