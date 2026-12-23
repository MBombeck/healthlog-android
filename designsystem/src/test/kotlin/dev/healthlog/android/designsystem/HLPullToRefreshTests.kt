package dev.healthlog.android.designsystem

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.healthlog.android.stores.SyncActivity
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncPhase
import dev.healthlog.android.stores.SyncStateReading
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A pull runs the page's own refresh and the exchange with the server, and only a finished exchange brings the check. */
class HLPullToRefreshTests(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var exchanges = 0
    private var refreshes = 0

    private inner class Sync(private val succeeds: Boolean) : SyncStateReading {
        override var phase by mutableStateOf(SyncPhase.idle)
        override val isLoading = false
        override val pendingOutboxCount = 0
        override val pendingSyncCount = 0
        override val showsDrainConfirmation = false
        override val lastSync: SyncActivity? = null
        override fun attention(now: Instant): SyncAttention? = null
        override suspend fun handshake() {
            exchanges += 1
            phase = if (succeeds) SyncPhase.done else SyncPhase.idle
        }
    }

    private fun pull(name: String, succeeds: Boolean) = capture(name, before = {
        onNodeWithTag("page").performTouchInput { swipeDown(startY = top + 300f, endY = bottom - 300f, durationMillis = 500) }
        waitUntil(20_000) {
            waitForIdle()
            exchanges == 1 && refreshes == 1
        }
        waitForIdle()
    }) {
        CompositionLocalProvider(LocalSyncState provides Sync(succeeds)) {
            HlPullToRefresh({ refreshes += 1 }) { HLPage(Modifier.testTag("page")) { Text("Seite") } }
        }
    }

    @Test
    fun `a pull asks the server, not only the page`() {
        assumeTrue(variant == CaptureVariant.germanLight)
        pull("refresh-done", succeeds = true)
        assertEquals(1 to 1, exchanges to refreshes)
    }
}
