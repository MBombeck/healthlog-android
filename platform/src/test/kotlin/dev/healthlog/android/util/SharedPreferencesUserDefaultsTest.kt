package dev.healthlog.android.util

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SharedPreferencesUserDefaultsTest {
    private fun defaults() = SharedPreferencesUserDefaults(ApplicationProvider.getApplicationContext())

    @Test
    fun `every kind of value survives a restart, as in memory`() {
        for (defaults in listOf<UserDefaults>(defaults(), InMemoryUserDefaults())) {
            defaults.set("text", forKey = "string")
            defaults.set(true, forKey = "bool")
            defaults.set(42, forKey = "integer")
            defaults.set(0.1, forKey = "double")
            defaults.set(listOf("b", "a", "b"), forKey = "array")
            val read = if (defaults is InMemoryUserDefaults) defaults else defaults()
            assertEquals("text", read.string("string"))
            assertEquals(true, read.bool("bool"))
            assertEquals(42, read.integer("integer"))
            assertEquals(0.1, read.double("double"), 0.0)
            assertEquals(listOf("b", "a", "b"), read.stringArray("array"))
            assertEquals(setOf("string", "bool", "integer", "double", "array"), read.keys)
        }
    }

    @Test
    fun `null removes, and another kind reads as nothing`() {
        val defaults = defaults()
        defaults.set("text", forKey = "a")
        assertEquals(0, defaults.integer("a"))
        assertNull(defaults.stringArray("a"))
        defaults.set(null, forKey = "a")
        assertFalse(defaults.contains("a"))
    }

    @Test
    fun `whoever watches hears of each change`() {
        val defaults = defaults()
        val heard = mutableListOf<String>()
        defaults.addObserver { heard += it }
        defaults.set(1, forKey = "a")
        defaults.removeObject(forKey = "a")
        assertEquals(listOf("a", "a"), heard)
    }
}
