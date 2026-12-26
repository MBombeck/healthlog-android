package dev.healthlog.android.designsystem

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IconMappingTests {
    private val fallback = "questionmark.circle"

    @Test
    fun `every name the server sends has a sign of its own, and the sign is drawn`() {
        val drawn = HLSymbols.names(ApplicationProvider.getApplicationContext<android.app.Application>().resources)
        assertTrue(LucideToSF.knownLucideNames.isNotEmpty())
        for (name in LucideToSF.knownLucideNames) {
            val symbol = LucideToSF.map(name)
            assertTrue(name, symbol != fallback)
            assertTrue("$name: $symbol", symbol in drawn)
        }
        assertTrue(fallback in drawn)
    }

    @Test
    fun `upper and lower case are the same name`() = assertEquals(setOf("trophy.fill"), listOf("trophy", "TROPHY", "TrOpHy", "Trophy").map(LucideToSF::map).toSet())

    @Test
    fun `an unknown name shows a sign that can be seen`() = assertEquals(listOf(fallback, fallback), listOf("ThisIsNotARealIcon", "").map(LucideToSF::map))

    @Test
    fun `the card of a hidden badge is no unknown name`() = assertEquals("questionmark.circle.fill", LucideToSF.map("HelpCircle"))
}
