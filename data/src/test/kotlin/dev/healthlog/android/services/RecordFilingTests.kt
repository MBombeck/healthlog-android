package dev.healthlog.android.services

import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** One form, one record. The rescue dose of a seizure has its own rule with its page. */
class RecordFilingTests {
    private data class Row(val id: Int, val text: String)

    private class Server {
        val rows = mutableListOf<Row>()
        private val answers = mutableMapOf<String, Row>()
        var losesAnswers = 0
        var refuses = false

        fun post(body: String, key: IdempotencyKey): Row {
            if (refuses) throw HLError.Server(status = 422, code = null, message = "no")
            val row = answers.getOrPut(key.raw + body) { Row(rows.size + 1, body).also { rows += it } }
            if (losesAnswers-- > 0) throw HLError.Network(HLError.Underlying.Timeout)
            return row
        }

        fun patch(row: Row, text: String): Row = Row(row.id, text).also { rows[row.id - 1] = it }
    }

    private val server = Server()
    private val filing = RecordFiling<String, Row>()

    private fun save(text: String): Row? = runBlocking {
        filing.save(
            text,
            create = { body, attempt ->
                try {
                    attempt.send(body) { sent, key -> server.post(sent, key) }
                } catch (_: HLError) {
                    null
                }
            },
            amend = { server.patch(it, text) },
        )
    }

    @Test
    fun `the answer lost, the text changed, saved again is one record with the new text`() {
        server.losesAnswers = 1
        assertNull(save("dose"))
        assertEquals("dose, lot AB12", save("dose, lot AB12")?.text)
        assertEquals(listOf(Row(1, "dose, lot AB12")), server.rows)
        assertEquals("dose, lot AB13", save("dose, lot AB13")?.text)
        assertEquals("from then on every save is an edit", 1, server.rows.size)
    }

    @Test
    fun `the answer lost and saved again unchanged is one record`() {
        server.losesAnswers = 1
        repeat(2) { save("dose") }
        assertEquals(listOf(Row(1, "dose")), server.rows)
    }

    @Test
    fun `a refused text was never filed, the corrected one is the record`() {
        server.refuses = true
        assertNull(save("dose"))
        server.refuses = false
        assertEquals("dose, corrected", save("dose, corrected")?.text)
        assertEquals(1, server.rows.size)
    }
}
