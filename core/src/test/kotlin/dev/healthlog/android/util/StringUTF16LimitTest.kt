package dev.healthlog.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

class StringUTF16LimitTest {
    @Test
    fun `a text is cut before the character that does not fit`() {
        val face = "\uD83D\uDE42"
        assertEquals("abc", "abc".limited(toUTF16 = 3))
        assertEquals("ab", "abc".limited(toUTF16 = 2))
        assertEquals("a", "a$face".limited(toUTF16 = 2))
        assertEquals("a$face", "a$face".limited(toUTF16 = 3))
        assertEquals("a letter keeps its accent or goes", "a", "ae\u0301".limited(toUTF16 = 2))
        assertEquals("", face.limited(toUTF16 = 1))
        assertEquals("", "".limited(toUTF16 = 5))
    }
}
