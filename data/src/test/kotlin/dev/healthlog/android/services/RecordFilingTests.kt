package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The save of a form that makes one record, over an answer that was lost. */
class RecordFilingTests {
    private val keys = mutableListOf<IdempotencyKey>()
    private val filed = mutableListOf<String>()
    private val amended = mutableListOf<String>()
    private var losesAnswer = false
    private val filing = RecordFiling<String, String>()

    /** As a store does it: the error becomes null. */
    private suspend fun save(text: String): String? = filing.save(
        text,
        create = { body, attempt ->
            try {
                attempt.send(body) { sent, key ->
                    if (key !in keys) filed += sent
                    keys += key
                    if (losesAnswer) throw HLError.Offline
                    "record of $sent"
                }
            } catch (_: HLError) {
                null
            }
        },
        amend = { landed -> "$landed, now $text".also { amended += it } },
    )

    @Test
    fun `one save files one record`() = runBlocking {
        assertEquals("record of a", save("a"))
        assertEquals(listOf("a"), filed)
        assertEquals(emptyList<String>(), amended)
    }

    @Test
    fun `text changed after a lost answer corrects the record that landed`() = runBlocking {
        losesAnswer = true
        assertNull(save("a"))
        losesAnswer = false
        assertEquals("record of a, now b", save("b"))
        assertEquals("never a second record", listOf("a"), filed)
        assertEquals("from then on every save is an edit", "record of a, now c", save("c"))
        assertEquals(listOf("a"), filed)
    }
}
