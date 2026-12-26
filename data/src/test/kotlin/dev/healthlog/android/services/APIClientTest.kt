package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.Medication
import dev.healthlog.android.stores.UnauthorizedHandlerRef
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.url
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class APIClientTest {
    @get:Rule
    val server = TestServer()

    @get:Rule
    val elsewhere = TestServer()

    private val expired = Answer.refusal(401, "auth.token.expired")
    private val rotated = Answer.data("""{"token":"bearer-2","refreshToken":"refresh-2"}""")
    private val profile = APIRequest.get<JsonObject>("/api/user/profile")

    private fun bearer(world: World) = world.keychain.getString(KeychainKey.authToken)

    @Test
    fun `an expired bearer is renewed once, however many requests met it`() = runBlocking {
        server.answer = { request ->
            when {
                request.url.encodedPath == "/api/auth/refresh" -> rotated.also { Thread.sleep(100) }
                request.headers["Authorization"] == "Bearer bearer-2" -> Answer.data("""{"ok":true}""")
                else -> expired
            }
        }
        val world = World(server)
        val coordinator = RefreshCoordinator(world.auth)
        world.api.setRefreshHandler { coordinator.attemptRefresh() }

        val answers = List(6) { index -> async { world.api.send(APIRequest.get<JsonObject>("/api/thing/$index")) } }.awaitAll()

        assertEquals(List(6) { JsonObject(mapOf("ok" to JsonPrimitive(true))) }, answers)
        assertEquals(1, server.asked.count { it == "POST /api/auth/refresh" })
        assertEquals("bearer-2", bearer(world))
        assertEquals("refresh-2", world.keychain.getString(KeychainKey.refreshToken))
        assertEquals("hermetic-user", world.keychain.getString(KeychainKey.userID))
    }

    /** The end of a session is set going and not waited for. The client does one thing at a time, so what is asked of it now comes after that. */
    private suspend fun World.afterWhatWasSetGoing() {
        api.selectedAccountID()
    }

    /** Whoever ends the session stops the requests, this one too. It must not be the one that is waited for. */
    @Test
    fun `the request that ends the session does not wait for its end`() = runBlocking {
        server.answer = { if (it.url.encodedPath == "/api/auth/refresh") Answer.refusal(401, "auth.refresh.invalid") else expired }
        val never = CompletableDeferred<Unit>()
        val world = World(server, onUnauthorized = { never.await() })
        world.api.setRefreshHandler { world.auth.refresh() }
        assertEquals(HLError.Unauthorized, withTimeout(10_000) { failure { world.api.send(profile) } })
    }

    @Test
    fun `a refresh the server refuses ends the session`() = runBlocking {
        server.answer = { if (it.url.encodedPath == "/api/auth/refresh") Answer.refusal(401, "auth.refresh.invalid") else expired }
        val ended = AtomicInteger()
        // Both requests report the end. It is taken as one.
        val once = UnauthorizedHandlerRef().apply { set { ended.incrementAndGet() } }
        val world = World(server, onUnauthorized = once::invoke)
        world.api.setRefreshHandler { world.auth.refresh() }

        assertEquals(HLError.Unauthorized, failure { world.api.send(profile) })
        world.afterWhatWasSetGoing()
        assertEquals(1, ended.get())
        assertEquals(listOf("GET /api/user/profile", "POST /api/auth/refresh"), server.asked)
    }

    @Test
    fun `a refresh that did not get through keeps the session`() = runBlocking {
        server.answer = { if (it.url.encodedPath == "/api/auth/refresh") Answer(503) else expired }
        val ended = AtomicInteger()
        val world = World(server, onUnauthorized = { ended.incrementAndGet() })
        world.api.setRefreshHandler { world.auth.refresh() }

        assertEquals(HLError.Unauthorized, failure { world.api.send(profile) })
        world.afterWhatWasSetGoing()
        assertEquals(0, ended.get())
        assertEquals("bearer-1", bearer(world))
        assertEquals("refresh-1", world.keychain.getString(KeychainKey.refreshToken))
    }

    @Test
    fun `a write is repeated with the same key`() = runBlocking {
        server.answer = { if (server.requests.size < 3) Answer(502) else Answer.data("{}") }
        World(server).api.sendVoid(APIRequest.post<EmptyPayload, _>("/api/things", mapOf("a" to 1)))

        assertEquals(3, server.requests.size)
        assertEquals(1, server.requests.map { it.headers["Idempotency-Key"] }.toSet().size)
        assertNotNull(server.requests[0].headers["Idempotency-Key"])
    }

    @Test
    fun `a limit is waited for as long as the server says`() = runBlocking {
        server.answer = {
            if (server.requests.size == 1) Answer(429, headers = mapOf("Retry-After" to "7")) else Answer.data("""{"ok":true}""")
        }
        val world = World(server)
        world.api.send(profile)
        assertEquals(2, server.requests.size)
        assertTrue("${world.waits}", world.waits.single() in 7.0..7.5)
    }

    @Test
    fun `a limit beyond a minute is left to the caller`() = runBlocking {
        server.answer = { Answer(429, headers = mapOf("Retry-After" to "900")) }
        assertEquals(HLError.RateLimited(retryAfter = 900.0), failure { World(server).api.send(profile) })
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `the app says which one it is`() = runBlocking {
        server.answer = { Answer.data("{}") }
        World(server).api.send(profile)
        assertEquals("HealthLog-Android/1.7.0 (dev.healthlog.app)", server.requests.single().headers["User-Agent"])
    }

    @Test
    fun `the bearer never goes to another server`() = runBlocking {
        server.answer = { Answer.data("{}") }
        val world = World(server)
        world.keychain.setString(checkNotNull(CredentialHostBinding.fingerprint(elsewhere.baseURL)), KeychainKey.credentialHostFingerprint)
        world.api.send(profile)
        assertNull(server.requests.single().headers["Authorization"])
        assertNull(bearer(world))
        assertNull(world.keychain.getString(KeychainKey.refreshToken))
    }

    @Test
    fun `a redirect to another host is followed without the credentials`() = runBlocking {
        server.answer = { Answer(307, headers = mapOf("Location" to "${elsewhere.baseURL}/api/user/profile")) }
        elsewhere.answer = { Answer.data("{}") }
        World(server).api.send(profile)
        assertEquals("Bearer bearer-1", server.requests.single().headers["Authorization"])
        assertNull(elsewhere.requests.single().headers["Authorization"])
    }

    @Test
    fun `a password never follows a redirect to another host`() = runBlocking {
        server.answer = { Answer(307, headers = mapOf("Location" to "${elsewhere.baseURL}/api/auth/login")) }
        val world = World(server, signedIn = false)
        failure { world.auth.login("person@example.org", "correct horse") }
        assertEquals(1, server.requests.size)
        assertEquals(0, elsewhere.requests.size)
    }

    @Test
    fun `a request bound to another account is not sent`() = runBlocking {
        val world = World(server)
        val error = failure { withContext(RequestOwnerBinding("somebody-else")) { world.api.send(profile) } }
        assertEquals(HLError.authenticatedSessionChanged, error)
        assertEquals(0, server.requests.size)
    }

    @Test
    fun `without the second factor the server demands, only the way there stays open`() = runBlocking {
        server.answer = { Answer.refusal(403, "auth.mfa.enrollment_required") }
        val world = World(server)
        assertEquals(HLError.MfaEnrollmentRequired, failure { world.api.send(profile) })
        assertEquals(HLError.MfaEnrollmentRequired, failure { world.api.send(APIRequest.get<List<Medication>>("/api/medications")) })
        assertEquals(1, server.requests.size)
        server.answer = { Answer.data("{}") }
        world.api.send(APIRequest.get<JsonObject>("/api/auth/me"))
        assertEquals("GET /api/auth/me", server.asked.last())
    }

    @Test
    fun `what the server says about a refusal reaches the page`() = runBlocking {
        val world = World(server)
        server.answer = { Answer(422, """{"data":null,"error":"The dose is too long","meta":{"errorCode":"medications.dose"}}""") }
        val refused = failure { world.api.send(profile) } as HLError.Server
        assertEquals(HLError.Server(422, "medications.dose", "The dose is too long"), refused)
        assertEquals("The dose is too long", refused.userFacingDescription)

        server.answer = { Answer(403, """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"labs"}}""") }
        assertEquals(HLError.ModuleDisabled("labs"), failure { world.api.send(profile) })

        server.answer = { Answer(200, "<html>hotel</html>") }
        assertTrue(failure { world.api.send(profile) } is HLError.Decoding)
        assertEquals(listOf(200, 403, 422), world.failureLog.snapshot().map { it.status })
    }

    /** From `MeasurementExcludedTests`. */
    @Test
    fun `an entry deleted or kept out of the sync is settled for good`() = runBlocking {
        val world = World(server)
        suspend fun refused(status: Int, meta: String): HLError {
            server.answer = { Answer(status, """{"data":null,"error":"Gone","meta":{$meta}}""") }
            return failure { world.api.send(profile) } as HLError
        }
        assertTrue(refused(410, """"errorCode":"measurement.excluded","reason":"excluded"""").isExcludedFromSync)
        val byReason = refused(410, """"errorCode":"measurement.gone","reason":"excluded"""")
        assertEquals(true to true, byReason.isExcludedFromSync to byReason.isFinalSyncRefusal)
        val deleted = refused(410, """"reason":"deleted_in_healthlog"""")
        assertEquals(Triple(true, false, true), Triple(deleted.isDeletedInHealthLog, deleted.isExcludedFromSync, deleted.isFinalSyncRefusal))
        assertEquals("another reason", false, refused(410, """"errorCode":"share.expired"""").isFinalSyncRefusal)
        assertEquals("another status", false, refused(422, """"errorCode":"measurement.excluded"""").isFinalSyncRefusal)
    }

    /** From `MeasurementBatchUploaderSlowServerTests`. */
    @Test
    fun `a bare conflict on the batch of readings means the first one still runs`() {
        fun inFlight(path: String, replay: String?, code: String?) = APIClient.isBatchConflictInFlight(
            HTTPURLResponse(url("https://test.healthlog.local$path"), 409, listOfNotNull(replay?.let { "X-Idempotent-Replay" to it })), code,
        )
        val batch = "/api/measurements/batch"
        assertTrue(inFlight(batch, replay = null, code = "http.conflict"))
        assertTrue(inFlight(batch, replay = null, code = null))
        assertTrue(inFlight(batch, replay = "false", code = "http.conflict"))
        assertEquals(false, inFlight(batch, replay = "true", code = "http.conflict"))
        assertEquals(false, inFlight(batch, replay = null, code = "measurement.excluded"))
        assertEquals(false, inFlight("/api/measurements", replay = null, code = "http.conflict"))
    }

    @Test
    fun `without a server nothing goes out`() {
        val world = World(server)
        val alone = APIClient(environment = environmentWithoutServer, keychain = world.keychain)
        assertEquals(HLError.ServerNotConfigured, runBlocking { failure { alone.send(profile) } })
    }

    private val environmentWithoutServer =
        AppEnvironment(baseURL = null, bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1")

    private suspend fun failure(body: suspend () -> Unit): Throwable = try {
        body()
        throw AssertionError("nothing went wrong")
    } catch (error: Exception) {
        error
    }
}
