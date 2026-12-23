package dev.healthlog.android.util

import dev.healthlog.android.Vectors
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalizedTest {
    @Test
    fun `resource names match the port tool`() = Vectors.stringNames.forEach { (key, name) ->
        assertEquals(name.jsonPrimitive.content, Localized.resourceName(key))
    }

    @Test
    fun `without a catalogue the key is the text`() {
        assertEquals("120 to 129", localized("%@ to %@", "120", "129"))
        assertEquals("b of a", localized("%2\$@ of %1\$@", "a", "b"))
        assertEquals("med.form.time.label 2", localized("med.form.time.label %lld", 2))
    }
}
