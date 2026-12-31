package dev.healthlog.android.app

import android.content.Context
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The page of docs/screenshots/iphone-medications-dark.png in the iOS
 * repository: the same phone, 440 points wide, the same medications, the same
 * moment. `port/picture.py` lays the two over each other and measures.
 */
class PictureCapture(private val variant: CaptureVariant) : ScreenCapture(variant, size = IntSize(440, 956)) {
    private fun medication(id: String, name: String, dose: String, last: String, next: String, times: String) =
        """{"id":"$id","name":"$name","dose":"$dose","active":true,"createdAt":"2026-03-02T08:00:00Z","lastTakenAt":"$last","nextDueAt":"$next",
        "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":[$times],"windowStart":"08:00"}]}"""

    private fun compliance(id: String, rate: Int): String {
        val window = """{"totalExpected":30,"taken":30,"skipped":0,"missed":0,"rate":$rate,"streak":4}"""
        return """{"medicationId":"$id","applicable":true,"compliance7":$window,"compliance30":$window}"""
    }

    private fun dose(id: String, medication: String, at: String, taken: String?) =
        """{"id":"$id","medicationId":"$medication","scheduledAt":"$at","status":"${if (taken == null) "pending" else "taken"}","takenAt":${taken?.let { "\"$it\"" }}}"""

    private val asked = CopyOnWriteArrayList<String>()

    private fun answer(chain: Interceptor.Chain): Response {
        asked += chain.request().url.encodedPath
        val data = when (chain.request().url.encodedPath) {
            "/api/medications" -> listOf(
                medication("lis", "Lisinopril", "10 mg", "2026-11-29T07:05:00Z", "2026-11-30T07:00:00Z", "\"08:00\""),
                medication("nap", "Naproxen", "250 mg", "2026-11-29T07:05:00Z", "2026-11-29T19:00:00Z", "\"08:00\",\"20:00\""),
                medication("tru", "Trulicity", "1.5 mg", "2026-11-23T08:05:00Z", "2026-11-30T08:00:00Z", "\"09:00\""),
            ).joinToString(",", "[", "]")
            "/api/medications/layout" -> """{"version":1,"order":["lis","nap","tru"],"updatedAt":"2026-11-01T08:00:00Z"}"""
            "/api/medications/intake" -> listOf(
                dose("l1", "lis", "2026-11-29T07:00:00Z", "2026-11-29T07:05:00Z"),
                dose("n1", "nap", "2026-11-29T07:00:00Z", "2026-11-29T07:05:00Z"),
                dose("n2", "nap", "2026-11-29T19:00:00Z", null),
            ).joinToString(",", "[", "]")
            "/api/medications/compliance" -> "[${compliance("lis", 100)},${compliance("nap", 97)},${compliance("tru", 100)}]"
            "/api/auth/me" -> """{"id":"user-1","username":"alex"}"""
            else -> null
        }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (data == null) 404 else 200).message("")
            .body("""{"data":$data,"error":null}""".toResponseBody("application/json".toMediaType())).build()
    }

    private fun container(): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = "https://health.example.org"
        // The first sync is over, else its strip lifts the bar when the answers take longer than half a second.
        val defaults = InMemoryUserDefaults(mapOf(FirstLoginSyncBanner.completedDefaultsKey to true))
        UserDefaults.standard = defaults
        return AppContainer(
            environment = AppEnvironment(baseURL = checkNotNull(url(server)), bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(
                    KeychainKey.serverURL to server, KeychainKey.deviceID to "device-1", KeychainKey.authToken to "bearer-1",
                    KeychainKey.refreshToken to "refresh-1", KeychainKey.userID to "user-1",
                ),
            ),
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        ).apply {
            appRouter.selectedTab = AppRouter.TabIdentifier.meds
            runBlocking { authStore.bootstrap() }
        }
    }

    @Test
    fun medications() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val container = container()
        val screen = capture(
            "picture-medications", moment = Instant.parse("2026-11-29T08:41:00Z"),
            before = {
                val store = container.medicationsStore
                try {
                    waitUntil(20_000) {
                        waitForIdle()
                        store.medications.size == 3 && store.complianceCardSnapshots.size == 3
                    }
                } catch (timeout: ComposeTimeoutException) {
                    throw AssertionError("${container.authStore.phase}; ${store.medications.size} medications, ${store.complianceCardSnapshots.keys}, ${store.error}; asked $asked", timeout)
                }
            },
        ) { AuthenticatedShell(container) }
        val texts = screen.texts.map { it.text.replace('\u202f', ' ') }
        assertEquals(
            listOf("Lisinopril 10 mg", "today, 8:05 AM", "tomorrow, 8:00 AM", "Naproxen 250 mg", "today, 8:00 PM", "Trulicity 1.5 mg", "Mon, Nov 23, 9:05 AM", "tomorrow, 9:00 AM"),
            texts.filter { "mg" in it || " AM" in it || " PM" in it }.distinct(),
        )
    }
}
