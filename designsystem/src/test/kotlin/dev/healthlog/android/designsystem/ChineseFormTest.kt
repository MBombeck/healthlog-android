package dev.healthlog.android.designsystem

import dev.healthlog.android.services.ai.MDRSafetyFilter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The ways round the Chinese rows: full width, spaces and invisible marks between the characters, traditional characters. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChineseFormTest {
    private val before = MDRSafetyFilter.simplified

    @Before
    fun install() {
        MDRSafetyFilter.simplified = IcuFormats::simplified
    }

    @After
    fun restore() {
        MDRSafetyFilter.simplified = before
    }

    @Test
    fun `the same claim written round the rows is refused`() {
        val evasions = checkNotNull(javaClass.getResource("/safety/chinese-evasions.txt")).readText().lines().filter { it.isNotEmpty() } + listOf("妳應該減少鹽分。", "您可能患有糖尿病，請把藥量減半。")
        assertEquals(emptyList<String>(), evasions.filterNot { MDRSafetyFilter.containsForbiddenPattern(it.replace("\\n", "\n")) })
    }

    @Test
    fun `traditional characters become simplified ones`() = assertEquals("你有高血压!", IcuFormats.simplified("你有高血壓!"))
}
