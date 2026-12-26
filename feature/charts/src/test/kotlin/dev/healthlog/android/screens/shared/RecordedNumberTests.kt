package dev.healthlog.android.screens.shared

import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.entryText
import dev.healthlog.android.models.entryValue
import dev.healthlog.android.screens.ScreensTest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cases of the server's own test, so a value reads the same in the app as on the web, and what a form does with one nobody touched. */
class RecordedNumberTests : ScreensTest() {
    private fun de(value: Double) = RecordedNumber.text(value, locale = Locale.GERMANY)
    private fun en(value: Double, printed: Double? = null) = RecordedNumber.text(value, printed, Locale.US)

    @Test
    fun `every recorded digit stays, a small one is never a zero`() {
        assertEquals(listOf("1,8", "0,123456", "12,3456", "5", "0,004", "0,035"), listOf(1.8, 0.123456, 12.3456, 5.0, 0.004, 0.035).map(::de))
        assertEquals(listOf("4.2", "0.0012", "0.00001", "-0.004", "0.3", "1,234.5678", "0"), listOf(4.20, 0.0012, 0.00001, -0.004, 0.1 + 0.2, 1234.5678, 0.0).map { en(it) })
    }

    @Test
    fun `a converted reading has the precision of its report`() {
        assertEquals("201", en(5.2 * 38.67, printed = 5.2))
        assertEquals("202.4", en(5.234 * 38.67, printed = 5.234))
        assertEquals("1,105", en(12.5 * 88.4, printed = 12.5))
    }

    @Test
    fun `a field shows every digit without grouping, and untouched it sends the stored number`() {
        fun entry(value: Double?) = RecordedNumber.entryText(value, Locale.GERMANY)
        assertEquals(listOf("", "0", "0,125", "1234,5", "-3,5"), listOf(null, 0.0, 0.125, 1234.5, -3.5).map(::entry))
        assertEquals(0.12500000000000003, RecordedNumber.entryValue("0,125", "0,125", 0.12500000000000003, 0.125)!!, 0.0)
        assertEquals(0.13, RecordedNumber.entryValue("0,13", "0,125", 0.125, 0.13)!!, 0.0)
        assertEquals("nothing typed is nothing", null, RecordedNumber.entryValue("", "0,125", 0.125, null))
    }
}
