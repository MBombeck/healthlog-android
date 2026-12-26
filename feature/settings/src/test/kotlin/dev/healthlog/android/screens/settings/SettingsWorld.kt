package dev.healthlog.android.screens.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.Bundle
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.UserDefaults
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String)

/**
 * The settings of an invented account. The real container talks to it, only the
 * wire is cut. What [answers] does not name is refused, what [silent] names is
 * not answered until it is taken out of it.
 */
class SettingsWorld(private val answers: Map<String, String> = account, silent: Set<String> = emptySet()) {
    val silent: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply { addAll(silent) }

    val asked = CopyOnWriteArrayList<Asked>()
    val opened = CopyOnWriteArrayList<String>()

    val container: AppContainer = run {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaults = InMemoryUserDefaults()
        UserDefaults.standard = defaults
        Bundle.main = shippedBuild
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
        val body = request.body?.let { Buffer().also(it::writeTo).readUtf8() }.orEmpty()
        val key = "${request.method} ${request.url.encodedPath}"
        asked += Asked(request.method, request.url.encodedPath, body)
        // A test that ends leaves the request alone, and with it the wait.
        val end = System.nanoTime() + TimeUnit.MINUTES.toNanos(1)
        while (key in silent && System.nanoTime() < end) Thread.sleep(10)
        val data = answers[key]
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(if (data != null) 200 else 422)
            .message("")
            .body((data?.let { """{"data":$it,"error":null}""" } ?: """{"data":null,"error":"refused","meta":{"errorCode":"test.refused"}}""").toResponseBody("application/json".toMediaType()))
            .build()
    }

    /** The stack of the More tab with [path] on it. */
    @Composable
    fun Stack(vararg path: Any) {
        val router = container.appRouter
        if (router.morePath.isEmpty()) router.morePath.addAll(path)
        val outside = LocalUriHandler.current
        CompositionLocalProvider(
            LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                    outside.openUri(uri)
                }
            },
        ) { NavigationStack(router.morePath, root = {}, destination = { if (it !in ofTheShell) HlMoreDestinations(it, container) }) }
    }

    companion object {
        /** Pages of other areas, which the shell draws. */
        private val ofTheShell = setOf<Any>(SettingsRoute.serverAccessHeaders, SettingsRoute.appleHealthDetail, SettingsRoute.insightsCustomization, WellbeingRoute.mentalWellbeing, MoreRoute.shareWithDoctor)

        /** What the app says about its own build, as a phone would show it. */
        val shippedBuild = Bundle("dev.healthlog.app", mapOf("CFBundleShortVersionString" to "1.0.0", "CFBundleVersion" to "100"))

        private const val LADDERS = """{"metricPriority":{"steps":["APPLE_HEALTH","WITHINGS","MANUAL"],"weight":["WITHINGS","APPLE_HEALTH","MANUAL"],"sleep":["WHOOP","APPLE_HEALTH"]}}"""

        private val WIDGETS = listOf("bp" to true, "weight" to true, "medications" to true, "recentWorkouts" to true, "sleep" to true, "steps" to true, "pulse" to false, "bodyFat" to false).withIndex().joinToString(
            ",", """{"version":1,"updatedAt":"2026-11-20T08:00:00.000Z","selectedScoreRings":["SLEEP_SCORE","READINESS"],"heroRingOrder":["HEALTH_SCORE","SLEEP_SCORE","READINESS"],"widgets":[""", "]}",
        ) { (order, widget) -> """{"id":"${widget.first}","order":$order,"visible":true,"tileVisible":${widget.second}}""" }

        val account: Map<String, String> = mapOf(
            "GET /api/dashboard/widgets" to WIDGETS,
            "PUT /api/dashboard/widgets" to WIDGETS,
            "GET /api/version" to """{"version":"1.51.0","buildSha":"d06ce36","builtAt":"2026-12-19T09:00:00Z","features":[]}""",
            "GET /api/user/profile" to """{"username":"robin","displayName":"Robin Example","email":"robin@example.org","dateOfBirth":"1984-05-17","gender":"OTHER","heightCm":178,"locale":"en","timezone":"Europe/Berlin","timeFormat":"AUTO","dateFormat":"AUTO","fullName":"Robin Example","insurerName":"Example Health","insuranceNumber":"A123456780","insurerIkNumber":"101575519"}""",
            "GET /api/auth/me" to """{"unitPreference":"metric","glucoseUnit":"mg/dL","timezone":"Europe/Berlin","modules":{"mood":true,"labs":true,"nutrients":false,"mcp":true,"timeline":true},"moduleAccess":{"imaging":"unavailable"},"coachReasoning":{"level":"low","preference":"low","maxLevel":"medium","available":true,"offIsReal":true},"ai":{"capabilities":{"coach":{"available":true,"onDeviceAllowed":false}},"usage":{"level":"standard","preference":"standard","source":"user","options":[{"level":"frugal","allowed":true,"estimatedTokensPerDay":4000},{"level":"standard","allowed":true,"estimatedTokensPerDay":21000},{"level":"full","allowed":false}],"measuredTokensPerDay":18200,"measuredDays":7}}}""",
            "GET /api/auth/me/mfa" to """{"totp":{"enabled":true},"recoveryCodesRemaining":7,"webauthn":[{"id":"k1","name":"Blue key","createdAt":"2026-08-02T10:00:00.000Z"}],"passkeyNudgeDismissed":true,"proofMethods":["totp","password"]}""",
            "GET /api/auth/passkeys" to """[{"id":"p1","name":"Laptop","credentialDeviceType":"multiDevice","createdAt":"2026-06-01T10:00:00.000Z","lastUsedAt":"2026-11-28T07:00:00.000Z"},{"id":"p2","credentialDeviceType":"singleDevice","createdAt":"2026-10-11T10:00:00.000Z"}]""",
            "GET /api/auth/me/sessions" to """{"sessions":[{"id":"s1","device":"HealthLog for Android","location":"Leipzig, Germany","ipMasked":"203.0.113.x","lastActiveAt":"2026-11-30T09:20:00.000Z","createdAt":"2026-11-20T09:00:00.000Z","isCurrent":true},{"id":"s2","device":"Firefox on Linux","ipMasked":"198.51.100.x","createdAt":"2026-11-02T09:00:00.000Z"}]}""",
            "GET /api/tokens" to """[{"id":"t1","name":"Kitchen display","permissions":["health:read"],"createdAt":"2026-09-01T10:00:00.000Z","lastUsedAt":"2026-11-29T10:00:00.000Z"},{"id":"t2","name":"Old script","permissions":["health:read","health:write"],"createdAt":"2026-02-01T10:00:00.000Z","revoked":true}]""",
            "GET /api/mcp/connections" to """[{"id":"c1","clientName":"Desk assistant","scope":"health:read health:write","createdAt":"2026-10-01T10:00:00.000Z","lastUsedAt":"2026-11-30T08:00:00.000Z"}]""",
            "GET /api/mcp/tokens" to """[{"id":"m1","name":"My health dashboard","permissions":["health:read"],"createdAt":"2026-11-01T10:00:00.000Z"}]""",
            "GET /api/auth/me/health-score-config" to """{"pillars":["BLOOD_PRESSURE","ACTIVITY","SLEEP","WELLBEING"],"excludedPillars":["GLYCAEMIA","ADIPOSITY","LIPIDS"],"hasSelection":true,"version":2,"updatedAt":"2026-11-01T10:00:00.000Z"}""",
            "GET /api/auth/me/source-priority" to LADDERS,
            "PUT /api/auth/me/source-priority" to LADDERS,
            "GET /api/withings/status" to """{"connected":true,"configured":true,"lastSyncedAt":"2026-11-30T08:10:00.000Z","health":{"state":"action_required","reason":"reauth_required","since":"2026-11-29T20:00:00.000Z","action":"reconnect"}}""",
            "GET /api/insights/coach/facts" to """{"facts":[{"id":"f1","category":"goal","text":"Would like to walk every evening.","confidence":0.9,"createdAt":"2026-11-12T09:00:00.000Z"},{"id":"f2","category":"preference","text":"Prefers short answers with one next step.","confidence":0.8,"createdAt":"2026-11-20T09:00:00.000Z"}]}""",
            "GET /api/insights/chat" to """{"conversations":[{"id":"v1","title":"Why is my pulse higher in the evening?","createdAt":"2026-11-28T18:00:00.000Z","updatedAt":"2026-11-28T18:06:00.000Z","messageCount":4},{"id":"v2","title":"","createdAt":"2026-11-20T18:00:00.000Z","updatedAt":"2026-11-20T18:06:00.000Z","messageCount":2}],"nextCursor":null}""",
            "GET /api/insights/chat/v1" to """{"id":"v1","title":"Why is my pulse higher in the evening?","createdAt":"2026-11-28T18:00:00.000Z","updatedAt":"2026-11-28T18:06:00.000Z","messageCount":2,"summary":"You asked about your resting pulse over the last month.","messages":[{"id":"n1","role":"user","content":"Why is my pulse higher in the evening?","createdAt":"2026-11-28T18:00:00.000Z"},{"id":"n2","role":"assistant","content":"Your evening readings are **6 bpm** higher on average. Most of them were taken soon after a walk.","createdAt":"2026-11-28T18:01:00.000Z"}]}""",
            "GET /api/coach/about-me" to """{"aboutMe":"I work shifts and like to swim.","conditions":"Hay fever","allergies":null,"coachFocus":"Better sleep","pendingQuestions":["How many hours do you usually sleep on work days?"],"updatedAt":"2026-11-20T09:00:00.000Z","maxChars":2000,"fieldMaxChars":500}""",
            "GET /api/auth/me/documents-auto-ai-read" to """{"documentsAutoAiRead":false}""",
            "GET /api/insights/settings" to """{"privacyMode":"aggregated"}""",
            "GET /api/auth/me/disable-coach" to """{"disableCoach":false}""",
            "GET /api/auth/me/coach-prefs" to """{"tone":"neutral","defaultWindow":"last30days"}""",
            "GET /api/whoop/status" to """{"connected":false,"configured":false}""",
            "GET /api/oura/status" to """{"connected":true,"configured":true,"available":true,"hasOwnCredentials":true,"lastSyncedAt":"2026-11-30T08:30:00.000Z","health":{"state":"limited","reason":"plan_limited","unavailable":[{"item":"HRV","cause":"plan"},{"item":"SpO2","cause":"plan"}]}}""",
            "GET /api/polar/status" to """{"connected":false,"configured":false,"available":true,"hasOwnCredentials":false}""",
            "GET /api/google-health/status" to """{"connected":false,"configured":false}""",
            "GET /api/garmin/status" to """{"connected":true,"configured":true,"lastSyncedAt":"2026-11-30T08:30:00.000Z","keyExpiry":{"state":"expiring","expiresAt":"2026-12-04T12:00:00.000Z","daysLeft":4},"health":{"state":"ok","reason":"data_arriving"}}""",
            "GET /api/dawarich/status" to """{"connected":true,"configured":true,"homePlaceSet":true,"health":{"state":"ok","reason":"data_arriving","lastSuccessAt":"2026-11-30T08:30:00.000Z"}}""",
            "GET /api/dawarich/places" to """{"places":[{"id":7,"name":"Home"},{"id":9,"name":"Work"}]}""",
            "GET /api/strava/status" to """{"connected":false,"configured":true}""",
            "GET /api/fitbit/status" to """{"connected":false}""",
            "GET /api/nightscout/status" to """{"connected":false}""",
            "GET /api/integrations/status" to """{"integrations":[{"integration":"dawarich","connected":true,"health":{"state":"ok","reason":"data_arriving"}}],"fitbitRemovalNotice":true}""",
            "GET /api/user/ai-provider" to """{"provider":"OPENAI","model":"gpt-5","hasAnthropicKey":false,"hasOpenaiKey":true,"hasLocalKey":false,"openaiKeyPreview":"…f7a1","aiAvailable":true,"managedBy":"user"}""",
        )
    }
}
