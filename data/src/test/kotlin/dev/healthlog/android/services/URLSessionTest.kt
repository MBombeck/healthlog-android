package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.context
import dev.healthlog.android.environment
import dev.healthlog.android.keychain
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.OutboxReplayService
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.util.APIRetryClock
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.url
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Never sent" and "sent, and no answer" are two different things: only the second may have reached the server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class URLSessionTest {
    @get:Rule
    val server = TestServer()

    @After
    fun letGo() = HLClock.release()

    private val short = URLSessionConfiguration(timeoutIntervalForRequest = 0.3, timeoutIntervalForResource = 0.6, waitsForConnectivity = true)

    /** The server at home, asked from outside: the connection is never made. */
    private class NeverConnects(private val times: AtomicInteger = AtomicInteger(Int.MAX_VALUE)) : SocketFactory() {
        val tried = AtomicInteger()
        override fun createSocket(): Socket = object : Socket() {
            override fun connect(endpoint: SocketAddress?, timeout: Int) {
                tried.incrementAndGet()
                if (times.getAndDecrement() > 0) throw SocketTimeoutException("failed to connect")
                super.connect(endpoint, timeout)
            }
        }

        override fun createSocket(host: String?, port: Int): Socket = createSocket()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = createSocket()
        override fun createSocket(host: InetAddress?, port: Int): Socket = createSocket()
        override fun createSocket(host: InetAddress?, port: Int, localHost: InetAddress?, localPort: Int): Socket = createSocket()
    }

    private fun code(session: URLSession, address: String = server.baseURL.toString()): URLError.Code = runBlocking {
        try {
            session.data(URLRequest(checkNotNull(url("$address/api/thing"))))
            throw AssertionError("it was answered")
        } catch (error: URLError) {
            error.code
        }
    }

    @Test
    fun `without a network nothing was sent`() {
        assertEquals(URLError.Code.notConnectedToInternet, code(URLSession(OkHttpClient(), short, isOnline = MutableStateFlow(false))))
        assertEquals(emptyList<String>(), server.asked)
    }

    @Test
    fun `a connection that never came up sent nothing`() =
        assertEquals(URLError.Code.notConnectedToInternet, code(URLSession(OkHttpClient.Builder().socketFactory(NeverConnects()).build(), short, isOnline = null)))

    /** The answers of the coach arrive line by line, by a way of their own. */
    @Test
    fun `a stream whose connection never came up sent nothing either`() = runBlocking {
        val session = URLSession(OkHttpClient.Builder().socketFactory(NeverConnects()).build(), short, isOnline = null)
        val error = try {
            session.stream(URLRequest(checkNotNull(url("${server.baseURL}/api/thing")))).close()
            null
        } catch (error: URLError) {
            error
        }
        assertEquals(URLError.Code.notConnectedToInternet, error?.code)
    }

    @Test
    fun `a server that takes the request and stays silent may have it`() {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { silent ->
            assertEquals(URLError.Code.timedOut, code(URLSession(OkHttpClient(), short, isOnline = null), "http://127.0.0.1:${silent.localPort}"))
        }
    }

    /** Answers every request but the second: that one it takes, and hangs up. */
    private class HangsUpOnTheSecond : AutoCloseable {
        val arrived = AtomicInteger()
        private val socket = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val address = "http://127.0.0.1:${socket.localPort}"

        init {
            thread(isDaemon = true) {
                while (true) {
                    val peer = try { socket.accept() } catch (_: IOException) { break }
                    thread(isDaemon = true) { peer.use { serve(it) } }
                }
            }
        }

        private fun serve(peer: Socket) {
            val reader = peer.getInputStream().bufferedReader()
            while (true) {
                val head = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
                if (head.isEmpty()) return
                val length = head.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
                repeat(length) { reader.read() }
                if (arrived.incrementAndGet() == 2) return
                peer.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}".encodeToByteArray()) }.flush()
            }
        }

        override fun close() = socket.close()
    }

    /** OkHttp sends a request again on its own when a connection it had kept breaks. A key makes that harmless, a link or a token has none. */
    @Test
    fun `what goes out once is not sent again by the connection either`() = runBlocking {
        for (once in listOf(false, true)) {
            HangsUpOnTheSecond().use { peer ->
                val session = URLSession(OkHttpClient(), URLSessionConfiguration(5.0, 10.0, waitsForConnectivity = false), isOnline = null)
                fun write() = URLRequest(checkNotNull(url("${peer.address}/api/thing"))).apply {
                    httpMethod = "POST"
                    httpBody = "{}".encodeToByteArray()
                    isOneShot = once
                }
                session.data(write())
                val error = try {
                    session.data(write())
                    null
                } catch (error: URLError) {
                    error
                }
                assertEquals("once: $once", if (once) URLError.Code.networkConnectionLost else null, error?.code)
                assertEquals("once: $once", if (once) 2 else 3, peer.arrived.get())
            }
        }
    }

    /** How often a client waited before another attempt. */
    private val pauses = AtomicInteger()

    private fun client(http: OkHttpClient) = APIClient(
        environment = environment(server), keychain = keychain(server), httpClient = http, isOnline = flowOf(true),
        retryClock = APIRetryClock(now = { HLClock.now() }, sleep = { pauses.incrementAndGet() }),
    )

    /** The first attempt was cut off on its way, the ones after it found no server: it may be there all the same. */
    @Test
    fun `one attempt that went out decides over all that did not`() = runBlocking {
        val gate = NeverConnects(AtomicInteger(0))
        val http = OkHttpClient.Builder().socketFactory(gate).retryOnConnectionFailure(false).addInterceptor { chain ->
            // From the second attempt on the connection never comes up.
            if (gate.tried.get() >= 1) throw java.net.ConnectException("Failed to connect to /127.0.0.1")
            chain.proceed(chain.request()).close()
            throw java.io.EOFException("unexpected end of stream")
        }.build()
        server.answer = { Answer.data("{}") }
        val error = try {
            client(http).sendVoid(APIRequest.post<EmptyPayload, _>("/api/things", mapOf("a" to 1)))
            null
        } catch (error: HLError) {
            error
        }
        assertEquals(1, server.requests.size)
        assertEquals(HLError.Network(HLError.Underlying.ConnectionLost), error)
    }

    /** A weekend away from the server at home. */
    @Test
    fun `what was written without a connection still goes out after two days`() = runBlocking {
        val friday = Instant.parse("2026-12-18T18:00:00Z")
        HLClock.hold(friday, ZoneId.of("Europe/Berlin"))
        val api = client(OkHttpClient.Builder().socketFactory(NeverConnects()).build())
        val outbox = OutboxQueue(OutboxStore.makeInMemory(context, PlainOutboxPayloads()), currentOwnerProvider = { "hermetic-user" })
        val repo = MedicationsRepository(api, outbox)
        val error = try {
            repo.create(MedicationsRepository.MedicationCreate(name = "Magnesium", dose = "300 mg"))
            null
        } catch (error: HLError) {
            error
        }
        assertEquals(HLError.Offline, error)
        assertEquals("a write is not tried again and again, the queue has it", 0, pauses.get())

        server.answer = { Answer.data("""{"id":"med-9","name":"Magnesium","dose":"300 mg","active":true,"schedules":[]}""") }
        val home = MedicationsRepository(client(OkHttpClient()), outbox)
        OutboxReplayService(outbox, home, currentUserProvider = { "hermetic-user" }, clock = { friday.plusSeconds(48 * 3600) }, pause = {}).runOnce()
        assertEquals(listOf("POST /api/medications"), server.asked)
        assertEquals(0, outbox.pendingCount())
        assertEquals(0, outbox.deadLetterCount())
    }
}
