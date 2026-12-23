package dev.healthlog.android.util

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyedDecodingContainerTest {
    @Serializable
    private data class Row(val id: String)

    private fun container(json: String) = KeyedDecodingContainer(hlJson.parseToJsonElement(json).jsonObject, hlJson)

    @Test
    fun `is as strict as Swift`() {
        val c = container("""{"text": "5", "number": 5, "whole": 30.0, "part": 30.5, "large": 3000000000, "flag": true, "word": "true", "none": null}""")
        assertEquals(5, c.decode<Int>("number"))
        assertEquals(30, c.decode<Int>("whole"))
        assertEquals(3_000_000_000, c.decode<Long>("large"))
        assertEquals(5.0, c.decode<Double>("number"), 0.0)
        assertTrue(c.decode<Boolean>("flag"))
        assertThrows(SerializationException::class.java) { c.decode<Int>("text") }
        assertThrows(SerializationException::class.java) { c.decode<Int>("part") }
        assertThrows(SerializationException::class.java) { c.decode<Int>("large") }
        assertThrows(SerializationException::class.java) { c.decode<String>("number") }
        assertThrows(SerializationException::class.java) { c.decode<Boolean>("word") }
        assertThrows(SerializationException::class.java) { c.decode<String>("none") }
        assertThrows(SerializationException::class.java) { c.decode<String>("absent") }
    }

    @Test
    fun `tells missing, null and wrong apart`() {
        val c = container("""{"none": null, "text": "a"}""")
        assertNull(c.decodeIfPresent<Int>("none"))
        assertNull(c.decodeIfPresent<Int>("absent"))
        assertThrows(SerializationException::class.java) { c.decodeIfPresent<Int>("text") }
        assertNull(tryOrNull { c.decodeIfPresent<Int>("text") })
        assertTrue(c.contains("none") && c.decodeNil("none"))
        assertTrue(!c.contains("absent"))
    }

    @Test
    fun `a broken element does not take the list with it`() {
        val c = container("""{"rows": [{"id": "a"}, {"id": 1}, null, "x", {"id": "b"}], "none": null}""")
        assertEquals(listOf(Row("a"), Row("b")), c.decodeLossyArray<Row>("rows"))
        assertEquals(emptyList<Row>(), c.decodeLossyArray<Row>("none"))
        assertEquals(emptyList<Row>(), c.decodeLossyArray<Row>("absent"))
    }
}
