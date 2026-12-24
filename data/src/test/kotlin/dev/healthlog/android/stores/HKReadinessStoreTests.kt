package dev.healthlog.android.stores

import dev.healthlog.android.util.InMemoryUserDefaults
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an account was asked and what it put off. The cases of iOS about
 * `computeState`, `lastSyncedAt` and `isConnected` guess what Health Connect
 * says by itself; [HealthAccessRequestTest] and `HealthConnectSyncTest` hold that.
 */
class HKReadinessStoreTests {
    private val defaults = InMemoryUserDefaults()
    private val pinnedNow = Instant.ofEpochSecond(1_715_673_600)

    private fun shows(user: String = "user-23", isConnected: Boolean = false, handsOver: Boolean = false, now: Instant = pinnedNow) =
        HKReadiness.shouldShowDashboardBanner(user, isConnected = isConnected, handsOver = handsOver, defaults = defaults, now = now)

    @Test
    fun dismissalCooldown() {
        assertTrue("nothing was put off yet", shows())
        HKReadiness.dismissBanner("user-23", defaults, now = pinnedNow)
        assertEquals(1_715_673_600.0, defaults.double(forKey = "hl.healthkit.bannerDismissedAt.user-23"), 0.0)
        assertFalse(shows())
        assertFalse(shows(now = pinnedNow.plusSeconds(24 * 60 * 60 - 1)))
        assertTrue("a day later it is there again", shows(now = pinnedNow.plusSeconds(24 * 60 * 60)))
        assertTrue("the next account never put it off", shows(user = "user-99"))
    }

    @Test
    fun requestedFlagPersists() {
        assertFalse(HKReadiness.hasEverRequestedAuthorization("user-7", defaults))
        HKReadiness.markAuthorizationRequested("user-7", defaults)
        assertTrue(HKReadiness.hasEverRequestedAuthorization("user-7", defaults))
        assertFalse(HKReadiness.hasEverRequestedAuthorization("user-99", defaults))
    }

    @Test
    fun `a phone that sends is not asked, and neither is one that kept the separate sync app`() {
        assertFalse(shows(isConnected = true))
        assertTrue("the app is there, but nobody was asked yet", shows(handsOver = true))
        HKReadiness.markAuthorizationRequested("user-23", defaults)
        assertFalse(shows(handsOver = true))
        assertTrue("asked, declined, and nothing sends", shows(handsOver = false))
    }
}
