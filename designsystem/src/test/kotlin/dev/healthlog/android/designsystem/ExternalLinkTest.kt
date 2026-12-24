package dev.healthlog.android.designsystem

import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExternalLinkTest {
    /** iOS asks `canOpenURL` first. Compose throws where a phone has no browser. */
    @Test
    fun `a link nothing can open leaves the app standing`() {
        val asked = mutableListOf<String>()
        val system = object : UriHandler {
            override fun openUri(uri: String) {
                asked += uri
                throw IllegalArgumentException("Can't open $uri.")
            }
        }
        LenientUriHandler(system).openUri("https://health.example.org")
        assertEquals(listOf("https://health.example.org"), asked)
    }
}
