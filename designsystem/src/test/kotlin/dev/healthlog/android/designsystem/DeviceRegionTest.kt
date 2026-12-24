package dev.healthlog.android.designsystem

import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS")
class DeviceRegionTest {
    private val context: android.app.Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `an American English phone in a German network is in Germany`() {
        shadowOf(context.getSystemService(TelephonyManager::class.java)).setNetworkCountryIso("de")
        assertEquals("DE", DeviceRegion.current(context))
    }

    @Test
    fun `the network goes before the card, and the card before the language`() {
        assertEquals("FR", DeviceRegion.resolve(network = "fr", sim = "de", language = "US", clock = "FR"))
        assertEquals("DE", DeviceRegion.resolve(network = "", sim = "de", language = "US", clock = "US"))
    }

    @Test
    fun `a tablet without a phone goes by its language only where the clock agrees`() {
        assertEquals("US", DeviceRegion.resolve(network = null, sim = null, language = "US", clock = "US"))
        assertEquals("US", DeviceRegion.resolve(network = null, sim = null, language = "US", clock = "001"))
        assertNull(DeviceRegion.resolve(network = null, sim = null, language = "US", clock = "DE"))
    }

    @Test
    fun `no country is no country`() {
        assertNull(DeviceRegion.resolve(network = "", sim = "", language = "", clock = "DE"))
        assertNull(DeviceRegion.resolve(network = "001", sim = null, language = null, clock = null))
    }
}
