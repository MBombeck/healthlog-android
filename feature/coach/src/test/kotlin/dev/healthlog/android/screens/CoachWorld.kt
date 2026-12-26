package dev.healthlog.android.screens

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * An invented account behind the real container, only the wire is cut. A value
 * of [answers] that begins with `raw:` goes back as it is, every other one in
 * the envelope of the server. What is not named is refused, [silent] is not
 * answered while the test runs, and without [online] the server is not found:
 * with no network at all a read waits a minute for one, as on iOS, and shows
 * what it shows while it loads.
 */
class CoachWorld(private val answers: Map<String, String> = account, private val silent: Set<String> = emptySet(), private val online: Boolean = true) {
    val asked = CopyOnWriteArrayList<String>()

    val container: AppContainer = run {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaults = InMemoryUserDefaults()
        UserDefaults.standard = defaults
        val keychain = InMemoryKeychain(
            mapOf(
                KeychainKey.serverURL to "https://health.example.org",
                KeychainKey.deviceID to "device-1",
                KeychainKey.authToken to "bearer-1",
                KeychainKey.refreshToken to "refresh-1",
                KeychainKey.userID to "user-1",
            ),
        )
        AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        ).apply { activateStoredSession() }
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = "${request.method} ${request.url.encodedPath}"
        asked += key
        if (!online) throw java.net.UnknownHostException("no network")
        val end = System.nanoTime() + TimeUnit.MINUTES.toNanos(1)
        while (key in silent && System.nanoTime() < end) Thread.sleep(10)
        val data = answers[key]
        val body = when {
            data == null -> """{"data":null,"error":"refused","meta":{"errorCode":"test.refused"}}"""
            data.startsWith("raw:") -> data.removePrefix("raw:")
            else -> """{"data":$data,"error":null}"""
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (data != null) 200 else 422).message("")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }

    /** A page on a stack, as the shell shows it. */
    @Composable
    fun Page(content: @Composable (onBack: () -> Unit) -> Unit) {
        val path = container.appRouter.morePath
        if (path.isEmpty()) path.add("page")
        NavigationStack(path, root = {}, destination = { content {} })
    }

    /** What the shell has read before anybody can open a page. */
    suspend fun load() {
        container.moduleGate.load()
        container.aiProviderStore.load()
    }

    companion object {
        /** The coach may answer, and somebody agreed that the provider reads along. */
        val account: Map<String, String> = mapOf(
            "GET /api/version" to """{"version":"1.51.0","buildSha":"d06ce36","builtAt":"2026-12-19T09:00:00Z","features":[]}""",
            "GET /api/auth/me" to me("""{"available":true,"onDeviceAllowed":false}"""),
            "GET /api/user/ai-provider" to """{"provider":"OPENAI","model":"gpt-5","hasAnthropicKey":false,"hasOpenaiKey":true,"hasLocalKey":false,"aiAvailable":true,"managedBy":"user"}""",
        )

        fun me(coach: String) =
            """{"unitPreference":"metric","glucoseUnit":"mg/dL","timezone":"Europe/Berlin","modules":{"mood":true,"labs":true,"timeline":true},"moduleAccess":{},"ai":{"capabilities":{"coach":$coach}}}"""
    }
}

private const val TIMEOUT = 20_000L

/** The stores answer on the main thread, which only runs while the test lets it. */
internal fun ComposeContentTestRule.until(condition: () -> Boolean) = waitUntil(TIMEOUT) {
    waitForIdle()
    condition()
}

internal fun ComposeContentTestRule.waitFor(what: SemanticsMatcher) = until { onAllNodes(what, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
internal fun ComposeContentTestRule.waitForTag(tag: String) = waitFor(hasTestTag(tag))

internal fun ComposeContentTestRule.tapTag(tag: String) {
    waitForTag(tag)
    settle()
    onNodeWithTag(tag).performScrollTo().performClick()
}
