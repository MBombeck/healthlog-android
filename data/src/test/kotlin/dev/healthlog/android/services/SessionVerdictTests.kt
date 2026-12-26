package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.indicatesDeadMfaTicket
import dev.healthlog.android.util.HLError
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ByteArraySerializer
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Who may end a session: HealthLog alone, in its answer to a refresh, and only with one of three codes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionVerdictTests {
    @get:Rule
    val server = TestServer()

    private val ended = AtomicInteger()
    private val expired = Answer.refusal(401, "auth.token.expired")
    private val html = "<html><body>sign in to the proxy</body></html>"
    private val foreign = listOf(html, "", """{"error":"No"}""", """{"data":{},"error":"No"}""", """{"error":"No","meta":{"errorCode":"auth.refresh.revoked"}}""")
    private val profile = APIRequest.get<JsonObject>("/api/user/profile")
    private val refreshed = Answer.data(listOf("token" to "bearer-2", "refreshToken" to "refresh-2").joinToString(",", "{", "}") { (key, value) -> "\"$key\":\"$value\"" })

    private suspend fun world(): World {
        server.requests.clear()
        ended.set(0)
        val world = World(server, onUnauthorized = { ended.incrementAndGet() })
        world.api.setRefreshHandler { world.auth.refresh() }
        return world
    }

    private suspend fun failure(body: suspend () -> Unit): HLError = try {
        body()
        throw AssertionError("nothing went wrong")
    } catch (error: HLError) {
        error
    }

    /** The end is set going and not waited for. The client does one thing at a time, so this comes after it. */
    private suspend fun World.ends(): Int {
        api.selectedAccountID()
        return ended.get()
    }

    private val reads: List<suspend (World) -> Unit> = listOf(
        { it.api.send(profile) },
        { it.api.streamLines(APIRequest(ByteArraySerializer(), HTTPMethod.get, "/api/stream", streaming = true)).toList() },
    )

    @Test
    fun `a proxy's 401 is a failure of the server and asks for no refresh`() = runBlocking {
        for (body in foreign) for (read in reads) {
            val world = world()
            server.answer = { Answer(401, body) }
            val error = failure { read(world) }
            assertEquals(body, HLError.Server(401, null, "HTTP 401", fromElsewhere = true), error)
            assertEquals("Server error. We're looking into it.", error.userFacingDescription)
            assertTrue(error.shouldPersistToOutbox)
            assertFalse(error.deniesData)
            assertEquals(1, server.requests.size)
            assertEquals(0, world.ends())
        }
    }

    private suspend fun endsAfter(refresh: Answer): Boolean {
        val world = world()
        server.answer = { if (it.url.encodedPath == "/api/auth/refresh") refresh else expired }
        assertEquals(HLError.Unauthorized, failure { world.api.send(profile) })
        assertEquals("$refresh", listOf("GET /api/user/profile", "POST /api/auth/refresh"), server.asked)
        assertEquals("the wipe is not the client's", "refresh-1", world.keychain.getString(KeychainKey.refreshToken))
        return world.ends() > 0
    }

    private val deadTokens = listOf("auth.refresh.reuse", "auth.refresh.revoked", "auth.refresh.invalid")

    @Test
    fun `only the three words about the refresh token end the session`() = runBlocking {
        for (code in deadTokens) assertTrue(code, endsAfter(Answer.refusal(401, code)))
        val others = foreign.map { Answer(401, it) } + listOf(
            Answer(401, """{"data":null,"error":"No"}"""), Answer.refusal(401, "http.unauthenticated"), Answer.refusal(401, "auth.token.expired"),
            Answer.refusal(409, "auth.refresh.superseded"), Answer.refusal(400, "auth.refresh.invalid"), Answer.refusal(403, "auth.refresh.revoked"),
            Answer(403, html), Answer(502),
        )
        for (answer in others) assertFalse("$answer", endsAfter(answer))
    }

    /** Nothing can renew it, so every request would fail from now on. */
    @Test
    fun `a session without a refresh token ends on the word about its bearer`() = runBlocking {
        suspend fun ends(answer: Answer): Int {
            val world = world()
            world.keychain.remove(KeychainKey.refreshToken)
            server.answer = { answer }
            for (read in reads) failure { read(world) }
            assertEquals("$answer: nothing to renew with", 0, server.asked.count { it == "POST /api/auth/refresh" })
            return world.ends()
        }
        assertTrue(ends(expired) > 0)
        for (answer in foreign.map { Answer(401, it) } + Answer.refusal(401, "auth.stepup.required") + Answer(503)) assertEquals("$answer", 0, ends(answer))
    }

    @Test
    fun `why the token is dead is read and changes nothing`() = runBlocking {
        fun saying(reason: String) = Answer(401, """{"data":null,"error":"No","meta":{"errorCode":"auth.refresh.invalid"$reason}}""")
        val cases = mapOf(
            ""","reason":"expired"""" to RefreshRefusalReason.expired, ""","reason":"ended"""" to RefreshRefusalReason.ended,
            ""","reason":"unknown"""" to RefreshRefusalReason.unknown, ""","reason":"moved"""" to RefreshRefusalReason.unknown,
            ""","reason":7""" to RefreshRefusalReason.unknown, "" to RefreshRefusalReason.unknown,
        )
        for ((reason, meant) in cases) {
            assertTrue(reason, endsAfter(saying(reason)))
            server.answer = { saying(reason) }
            assertEquals(reason, meant, RefreshRefusalReason.of(failure { world().api.sendVoid(APIRequest<EmptyPayload>(HTTPMethod.post, AuthService.refreshPath, maxRetries = 0)) }))
        }
        assertEquals(RefreshRefusalReason.unknown, RefreshRefusalReason.of(HLError.Offline))
    }

    @Test
    fun `a route that stays at 401 after a refresh fails alone`() = runBlocking {
        for (read in reads) {
            val world = world()
            server.answer = { if (it.url.encodedPath == "/api/auth/refresh") refreshed else expired }
            assertEquals(HLError.Unauthorized, failure { read(world) })
            assertEquals(1, server.asked.count { it == "POST /api/auth/refresh" })
            assertEquals(3, server.requests.size)
            assertEquals(0, world.ends())
            assertEquals("refresh-2", world.keychain.getString(KeychainKey.refreshToken))
        }
    }

    @Test
    fun `a route of the sign-in never ends a session`() = runBlocking {
        val world = world()
        server.answer = { Answer(401, """{"data":null,"error":"No"}""") }
        for (path in listOf("/api/auth/login", "/api/auth/passkey/register-options", "/api/auth/logout")) {
            failure { world.api.sendVoid(APIRequest<EmptyPayload>(HTTPMethod.post, path, maxRetries = 0)) }
        }
        assertEquals(3, server.requests.size)
        assertEquals(0, world.ends())
    }

    @Test
    fun `no 401 says that the account is gone`() = runBlocking {
        for (body in foreign + """{"data":null,"error":"No","meta":{"errorCode":"auth.token.expired"}}""") {
            server.answer = { Answer(401, body) }
            assertEquals(body, AccountProbeOutcome.inconclusive, world().auth.probeAccountStatus())
        }
        assertEquals(AccountProbeOutcome.inconclusive, World(server, signedIn = false).auth.probeAccountStatus())
        server.answer = { Answer.data("{}") }
        assertEquals(AccountProbeOutcome.exists, world().auth.probeAccountStatus())
    }

    @Test
    fun `a proxy's 401 closes no second factor`() {
        assertTrue(AuthStore.indicatesDeadMfaTicket(HLError.Server(401, null, "Challenge expired")))
        assertFalse(AuthStore.indicatesDeadMfaTicket(HLError.Server(401, null, "Challenge expired", fromElsewhere = true)))
    }
}
