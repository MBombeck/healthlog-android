package dev.healthlog.android

import dev.healthlog.android.util.URL
import dev.healthlog.android.util.url
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.rules.ExternalResource

/** What a test server answers. */
data class Answer(val status: Int, val body: String = "", val headers: Map<String, String> = emptyMap()) {
    companion object {
        /** The request arrives and the line breaks before anything comes back. */
        val lost = Answer(0)

        /** `{ data, error: null }` */
        fun data(json: String): Answer = Answer(200, """{"data":$json,"error":null}""")
        fun refusal(status: Int, code: String, message: String = "refused"): Answer =
            Answer(status, """{"data":null,"error":"$message","meta":{"errorCode":"$code"}}""")
    }
}

/** A real HTTP server on this machine: what is asked of it went through OkHttp. */
class TestServer : ExternalResource() {
    private val server = MockWebServer()

    /** In the order they came. */
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile
    var answer: (RecordedRequest) -> Answer = { Answer(404) }

    /** The bytes of a picture, in place of the text of an [answer] that is a 200. */
    @Volatile
    var picture: ByteArray? = null

    val baseURL: URL
        get() = checkNotNull(url("http://${server.hostName}:${server.port}"))

    /** "GET /api/medications" for every request. */
    val asked: List<String>
        get() = requests.map { "${it.method} ${it.url.encodedPath}" }

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val picture = picture
                val answer = answer(request)
                if (picture != null) return MockResponse.Builder().setHeader("Content-Type", "image/jpeg").body(Buffer().write(picture)).build()
                if (answer == Answer.lost) return MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()
                return MockResponse.Builder().code(answer.status).setHeader("Content-Type", "application/json").body(answer.body)
                    .apply { answer.headers.forEach { (name, value) -> setHeader(name, value) } }
                    .build()
            }
        }
        server.start()
    }

    /** Nobody listens at its address any more. */
    fun stop() = server.close()

    override fun after() = server.close()
}
