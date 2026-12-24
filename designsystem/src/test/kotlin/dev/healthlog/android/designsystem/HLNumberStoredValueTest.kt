package dev.healthlog.android.designsystem

import dev.healthlog.android.util.LocaleFormats
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A number field shows fewer places than a number can have. Opening a form and saving it must not round what is stored. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HLNumberStoredValueTest {
    private val before = LocaleFormats.current

    @Before
    fun install() {
        LocaleFormats.current = IcuFormats
    }

    @After
    fun restore() {
        LocaleFormats.current = before
    }

    private fun state(of: String, stored: Double?, locale: Locale = Locale.GERMANY) = HLNumberEntry.state(of, stored, range = null, fractionDigits = 0..2, locale)

    @Test
    fun `left as it was written it is the stored number`() {
        assertEquals("0,13", HLNumberEntry.text(0.126, 0..2, Locale.GERMANY))
        assertEquals(HLNumberEntry.State.Valid(0.126), state("0,13", stored = 0.126))
        assertEquals(HLNumberEntry.State.Valid(0.126), state("0.13", stored = 0.126, Locale.US))
    }

    @Test
    fun `typed anew it is what is typed`() {
        assertEquals(HLNumberEntry.State.Valid(0.14), state("0,14", stored = 0.126))
        assertEquals(HLNumberEntry.State.Valid(0.13), state("0,13", stored = null))
        assertEquals(HLNumberEntry.State.Empty, state("", stored = 0.126))
    }

    /** The stored number is outside of what the field takes, and stays a mistake until somebody puts it right. */
    @Test
    fun `out of range stays out of range`() =
        assertEquals(HLNumberEntry.State.OutOfRange, HLNumberEntry.state("250", stored = 250.0, range = 0.0..200.0, fractionDigits = 0..0, Locale.GERMANY))
}
