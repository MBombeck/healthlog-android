package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.models.WhoopStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class IntegrationConnectedStateTests {
    private fun whoop(connected: Boolean, configured: Boolean) = WhoopStatus(connected, configured, null, null, null, null, null, null)

    @Test
    fun whoopNeedsBoth() {
        assertEquals(true, IntegrationConnectedState.whoop(whoop(connected = true, configured = true)))
        assertEquals(false, IntegrationConnectedState.whoop(whoop(connected = false, configured = true)))
        assertEquals(false, IntegrationConnectedState.whoop(whoop(connected = true, configured = false)))
        assertEquals(null, IntegrationConnectedState.whoop(null))
    }
}
