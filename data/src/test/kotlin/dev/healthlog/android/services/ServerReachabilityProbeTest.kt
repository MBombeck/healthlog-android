package dev.healthlog.android.services

import dev.healthlog.android.util.localized
import dev.healthlog.android.util.url
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** iOS has its sentences from the system, in the language of the phone. Android has them in English, from the network stack. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "de")
class ServerReachabilityProbeTest {
    private fun message(failure: IOException): String = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { throw failure }).build()
        val outcome = ServerReachabilityProbe(httpClient = client).probe(checkNotNull(url("https://health.example")), userAgent = "test")
        (outcome as ServerReachabilityProbe.Outcome.TransportFailure).message
    }

    @Test
    fun `why a server was not reached is said in the language of the app`() {
        assertEquals(localized("android.probe.unknownHost"), message(UnknownHostException("Unable to resolve host \"health.example\": No address associated with hostname")))
        assertEquals(localized("android.probe.certificate"), message(SSLHandshakeException("Trust anchor for certification path not found.")))
        assertEquals(localized("android.probe.noAnswer"), message(IOException("Failed to connect to health.example/192.0.2.1:443")))
    }
}
