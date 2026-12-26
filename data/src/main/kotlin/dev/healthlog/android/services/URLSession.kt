package dev.healthlog.android.services

import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.ServerAccessHeaders
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.hostName
import dev.healthlog.android.util.resultOf
import dev.healthlog.android.util.url
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.UnknownHostException
import java.time.Duration
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/** `URLError`: what went wrong below HTTP. */
class URLError(
    val code: Code,
    message: String?,
    val failingURL: URL? = null,
    /** False only when it is certain that nothing of the request went out (`AttemptTrace.mayHaveLeftTheDevice`). */
    val mayHaveLeftTheDevice: Boolean = true,
) : IOException(message) {
    enum class Code {
        timedOut,
        notConnectedToInternet,
        networkConnectionLost,
        cannotFindHost,
        secureConnectionFailed,
        cancelled,
        other,
    }
}

/** What one of the client's sessions differs in. Seconds. */
class URLSessionConfiguration(
    /** The longest pause of the connection. */
    val timeoutIntervalForRequest: Double,
    /** The longest time for all of it. */
    val timeoutIntervalForResource: Double,
    /** Without a network, wait for one instead of failing at once. */
    val waitsForConnectivity: Boolean,
)

/** `URLSession` over OkHttp. No cookies and no stored answers: the bearer is the only credential, and no health data lies in a cache file. */
class URLSession(
    base: OkHttpClient,
    private val configuration: URLSessionConfiguration,
    private val isOnline: Flow<Boolean>?,
) {
    // Redirects are followed below, where the credentials are taken off.
    private val client: OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(seconds(configuration.timeoutIntervalForRequest))
        .readTimeout(seconds(configuration.timeoutIntervalForRequest))
        .writeTimeout(seconds(configuration.timeoutIntervalForRequest))
        .callTimeout(seconds(configuration.timeoutIntervalForResource))
        .eventListenerFactory { call -> call.request().tag(Departure::class.java) ?: EventListener.NONE }
        .build()

    /** OkHttp sends again by itself after a 503 with "Retry-After: 0", whatever the body says. */
    private val onceClient: OkHttpClient by lazy {
        client.newBuilder().addNetworkInterceptor { chain ->
            val answer = chain.proceed(chain.request())
            if (answer.code == 503) answer.newBuilder().removeHeader("Retry-After").build() else answer
        }.build()
    }

    /** OkHttp sends a body again on a new connection when the old one broke. Not this one. */
    private class OneShotBody(private val bytes: ByteArray) : RequestBody() {
        override fun contentType(): MediaType? = null
        override fun contentLength(): Long = bytes.size.toLong()
        override fun isOneShot(): Boolean = true
        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
        }
    }

    /** Notes whether anything of a request left the device. Only then can the server have it. */
    private class Departure : EventListener() {
        @Volatile
        var happened = false
            private set

        override fun requestHeadersStart(call: Call) {
            happened = true
        }
    }

    private val Call.hasDeparted: Boolean
        get() = request().tag(Departure::class.java)?.happened ?: true

    /** The whole answer. Throws [URLError] when none came. [connectivityGrace] is the longest wait for a network; null waits as long as the session. */
    suspend fun data(request: URLRequest, connectivityGrace: Double? = null): Pair<ByteArray, HTTPURLResponse> {
        waitForConnectivity(request, connectivityGrace)
        var current = request
        repeat(maximumRedirects) {
            val (body, response) = send(current)
            val target = redirect(from = current, answer = response) ?: return body to response
            current = ServerAccessHeaders.followedRedirect(original = request, proposed = target) ?: return body to response
        }
        throw URLError(URLError.Code.other, "too many redirects", current.url)
    }

    /**
     * `bytes(for:)`: the head of the answer, and its lines as they arrive. The
     * lines have to be read or the answer [StreamedAnswer.close]d. A redirect is
     * not followed.
     */
    internal suspend fun stream(request: URLRequest): StreamedAnswer {
        waitForConnectivity(request)
        val call = call(request)
        val response = suspendCancellableCoroutine<Response> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) =
                    continuation.resumeWithException(urlError(e, request.url, departed = call.hasDeparted))

                override fun onResponse(call: Call, response: Response) = continuation.resume(response) { _, unread, _ -> unread.close() }
            })
        }
        return StreamedAnswer(request.url, call, response)
    }

    /** An answer that is still arriving. */
    internal class StreamedAnswer(private val url: URL, private val call: Call, private val response: Response) : Closeable {
        val http = HTTPURLResponse(url, response.code, response.headers.toList())

        /** Every line, blank ones too: they end an event. Whoever stops collecting ends the connection. */
        val lines: Flow<String> = flow {
            use { while (true) emit(reading { response.body.source().readUtf8Line() } ?: break) }
        }

        /** All of it at once, for the few words of a refusal. */
        suspend fun body(): ByteArray = use { reading { response.body.bytes() } }

        /** A read blocks its thread. Only the end of the call wakes it up. */
        private suspend fun <T> reading(read: () -> T): T = coroutineScope {
            val result = async(Dispatchers.IO) { resultOf(read) }
            try {
                result.await()
            } catch (cancellation: CancellationException) {
                call.cancel()
                throw cancellation
            }
        }.getOrElse { throw (it as? IOException)?.let { error -> urlError(error, url, receiving = true) } ?: it }

        override fun close() = response.close()
    }

    private suspend fun waitForConnectivity(request: URLRequest, grace: Double? = null) {
        if (!configuration.waitsForConnectivity || isOnline == null) return
        withTimeoutOrNull(seconds(grace ?: configuration.timeoutIntervalForResource).toMillis()) { isOnline.first { it } }
            ?: throw URLError(URLError.Code.notConnectedToInternet, "no network", request.url, mayHaveLeftTheDevice = false)
    }

    /** What a redirect asks for: everything but 307 and 308 turns into a GET without a body. */
    private fun redirect(from: URLRequest, answer: HTTPURLResponse): URLRequest? {
        if (answer.statusCode !in setOf(301, 302, 303, 307, 308)) return null
        val location = answer.value(forHTTPHeaderField = "Location") ?: return null
        val target = from.url.absoluteString.toHttpUrlOrNull()?.resolve(location)?.toString()?.let(::url) ?: return null
        return from.copy().apply {
            url = target
            if (answer.statusCode < 307 && httpMethod != "GET") {
                httpMethod = "GET"
                httpBody = null
                setValue(null, forHTTPHeaderField = "Content-Type")
            }
        }
    }

    private suspend fun send(request: URLRequest): Pair<ByteArray, HTTPURLResponse> = call(request).await(request)

    private fun call(request: URLRequest): Call {
        val address = request.url.absoluteString.toHttpUrlOrNull()
            ?: throw URLError(URLError.Code.other, "unsupported address", request.url)
        val builder = Request.Builder().url(address).tag(Departure::class.java, Departure())
        for ((name, value) in request.allHTTPHeaderFields) builder.header(name, value)
        val body = request.httpBody ?: if (request.httpMethod in setOf("POST", "PUT", "PATCH")) ByteArray(0) else null
        builder.method(request.httpMethod, if (request.isOneShot && body != null) OneShotBody(body) else body?.toRequestBody())
        val timeout = request.timeoutInterval
        val base = if (request.isOneShot) onceClient else client
        val http = if (timeout == null) base else base.newBuilder().readTimeout(seconds(timeout)).callTimeout(seconds(timeout)).build()
        return http.newCall(builder.build())
    }

    private suspend fun Call.await(request: URLRequest): Pair<ByteArray, HTTPURLResponse> = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                continuation.resumeWithException(urlError(e, request.url, departed = call.hasDeparted))

            override fun onResponse(call: Call, response: Response) {
                val answer = try {
                    response.use { it.body.bytes() to HTTPURLResponse(request.url, it.code, it.headers.toList()) }
                } catch (error: IOException) {
                    continuation.resumeWithException(urlError(error, request.url, receiving = true))
                    return
                }
                continuation.resume(answer)
            }
        })
    }

    companion object {
        /** As many as URLSession follows. */
        private const val maximumRedirects = 20

        private val cutOff = Regex("reset|abort|closed|broken|unexpected end of stream", RegexOption.IGNORE_CASE)

        private fun seconds(value: Double): Duration = Duration.ofMillis((value * 1000).toLong())

        /**
         * Not [departed]: the time ran out, or the connection broke, before
         * anything was sent. iOS 1.7 calls that a timeout like an answer that
         * was lost, and a write that waited for a day was given up as "may
         * have arrived" without ever having been sent.
         */
        internal fun urlError(error: IOException, url: URL, receiving: Boolean = false, departed: Boolean = true): URLError {
            val code = when {
                error is InterruptedIOException -> URLError.Code.timedOut
                error is UnknownHostException -> URLError.Code.cannotFindHost
                error is SSLPeerUnverifiedException || error is SSLHandshakeException -> URLError.Code.secureConnectionFailed
                error.message == "Canceled" -> URLError.Code.cancelled
                receiving || error is EOFException || error is SSLException -> URLError.Code.networkConnectionLost
                // A refused connection says "Failed to connect", a cut one says one of these.
                error.message?.contains(cutOff) == true -> URLError.Code.networkConnectionLost
                else -> URLError.Code.other
            }
            val neverSent = !departed && (code == URLError.Code.timedOut || code == URLError.Code.networkConnectionLost)
            return URLError(
                if (neverSent) URLError.Code.notConnectedToInternet else code,
                error.message ?: "${error.javaClass.simpleName} ${url.hostName.orEmpty()}",
                url,
                mayHaveLeftTheDevice = departed,
            )
        }
    }
}
