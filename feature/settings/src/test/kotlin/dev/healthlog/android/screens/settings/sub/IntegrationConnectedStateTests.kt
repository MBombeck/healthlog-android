package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.models.WhoopStatus
import dev.healthlog.android.models.WithingsStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class IntegrationConnectedStateTests {
    private fun whoop(connected: Boolean, configured: Boolean) = WhoopStatus(connected, configured, null, null, null, null, null, null)
    private fun withings(connected: Boolean) = WithingsStatus(
        connected = connected, configured = connected, lastSyncedAt = null, connectedAt = null, tokenRefreshFailed = null, tokenExpiresAt = null, scope = null,
    )

    @Test
    fun whoopNeedsBoth() {
        assertEquals(true, IntegrationConnectedState.whoop(whoop(connected = true, configured = true)))
        assertEquals(false, IntegrationConnectedState.whoop(whoop(connected = false, configured = true)))
        assertEquals(false, IntegrationConnectedState.whoop(whoop(connected = true, configured = false)))
        assertEquals(null, IntegrationConnectedState.whoop(null))
    }

    @Test
    fun withingsAsItIs() {
        assertEquals(true, IntegrationConnectedState.withings(withings(connected = true)))
        assertEquals(false, IntegrationConnectedState.withings(withings(connected = false)))
        assertEquals(null, IntegrationConnectedState.withings(null))
    }
}
