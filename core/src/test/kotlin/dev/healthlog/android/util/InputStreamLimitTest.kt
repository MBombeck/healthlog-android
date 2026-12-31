package dev.healthlog.android.util

import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InputStreamLimitTest {
    /** A film: it does not end as long as somebody reads. */
    private class Endless : InputStream() {
        var read = 0L
        var isClosed = false
        override fun read(): Int = 0.also { read += 1 }
        override fun read(into: ByteArray, off: Int, len: Int): Int = len.also { read += it }
        override fun close() {
            isClosed = true
        }
    }

    @Test
    fun `a file is read up to the limit and whole`() {
        assertEquals("12345", "12345".byteInputStream().readWithin(5).utf8())
        assertEquals(0, "".byteInputStream().readWithin(5).size)
        assertThrows(FileTooLarge::class.java) { "123456".byteInputStream().readWithin(5) }
    }

    @Test
    fun `a file without an end is let go soon after the limit`() {
        val film = Endless()
        val refusal = assertThrows(FileTooLarge::class.java) { film.readWithin(1_000_000) }
        assertEquals(1_000_000, refusal.limit)
        assertTrue("${film.read} bytes were read", film.read < 1_200_000)
        assertTrue(film.isClosed)
    }
}
