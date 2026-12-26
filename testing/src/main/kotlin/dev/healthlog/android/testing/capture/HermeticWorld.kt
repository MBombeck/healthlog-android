package dev.healthlog.android.testing.capture

import dev.healthlog.android.testing.server.testClient
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/**
 * The server of the iOS UI tests, so a capture of ours shows the same person at
 * the same moment as the capture of the iPhone it is compared with:
 *
 * ```
 * private lateinit var world: HermeticWorld
 * @Test fun list() {
 *     world = HermeticWorld("00-meds-top", variant)
 *     capture("00-meds-top", world.moment, world.zone) { AuthenticatedShell(container(world.client)) }
 *     world.report()
 * }
 * ```
 *
 * It answers with what the iPhone got when its picture was taken
 * (`testing/hermetic/captures`, written by `port/reference.py import`), and until
 * there is such a picture with what the fixtures of iOS say for one moment
 * (`testing/hermetic/sweep.json`, written by `tools/requests/generate.sh <iOS> world`).
 *
 * A read nobody knows gets the empty answer iOS gives and stands in
 * `probe/unanswered.txt`. What was asked stands in `probe/asked-<variant>.jsonl`;
 * `port/treediff.py` compares it with what the iPhone asked.
 */
class HermeticWorld(private val capture: String, private val variant: CaptureVariant) {
    private val world: JsonObject = Json.parseToJsonElement(checkNotNull(text(capture, variant)) { MISSING }).jsonObject
    private val answers: Map<String, JsonObject> = world.getValue("answers").jsonObject.entries.associate { (question, answer) -> sorted(question) to answer.jsonObject }

    /** A question that names the time, asked a few seconds later or earlier than on the iPhone. */
    private val anytime: Map<String, JsonObject> = answers.mapKeys { it.key.replace(TIME, "") }
    private val lists: Set<String> = world.getValue("lists").jsonArray.map { it.jsonPrimitive.content }.toSet()

    val moment: Instant = Instant.parse(world.getValue("moment").jsonPrimitive.content)
    val zone: ZoneId = ZoneId.of(world.getValue("zone").jsonPrimitive.content)

    private val asked = ConcurrentLinkedQueue<JsonObject>()
    private val unanswered = ConcurrentSkipListSet<String>()

    private val underway = AtomicInteger()
    private val answered = AtomicInteger()
    private var seen = -1
    private var looks = 0

    /**
     * Nothing is asked and nothing was answered for a while: the page shows what
     * it is going to show. For the condition of `waitUntil`, which looks every
     * ten milliseconds.
     */
    fun isQuiet(): Boolean {
        val now = answered.get()
        looks = if (underway.get() > 0 || now != seen) 0 else looks + 1
        seen = now
        return looks > 30
    }

    val client: OkHttpClient = testClient().addInterceptor { chain ->
        underway.incrementAndGet()
        try {
            answer(chain)
        } finally {
            answered.incrementAndGet()
            underway.decrementAndGet()
        }
    }.build()

    /** Leaves what was asked, and what nobody knew, beside the capture. */
    fun report() {
        val folder = File("build/outputs/captures/$capture/probe").apply { mkdirs() }
        folder.resolve("asked-${variant.name}.jsonl").writeText(asked.joinToString("") { "$it\n" })
        if (unanswered.isNotEmpty()) folder.resolve("unanswered.txt").writeText(unanswered.joinToString("") { "$it\n" })
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        asked += line(request)
        val path = request.url.encodedPath
        val question = (if (request.method == "GET") "" else "${request.method} ") + sorted(request.url)
        val row = answers[question] ?: anytime[question.replace(TIME, "")] ?: if (request.method == "GET") answers[path] else null
        if (row == null && path !in lists) unanswered += "${request.method} ${sorted(request.url)}"
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("")
            .code(row?.getValue("status")?.jsonPrimitive?.int ?: 200)
            .body(row?.let(::body) ?: (if (path in lists) "[]" else "{}").toResponseBody(JSON))
            .build()
    }

    /** JSON as it is, other text as it stands, bytes behind "base64:", as `HermeticRecorder` of iOS writes them. */
    private fun body(row: JsonObject): ResponseBody {
        val body: JsonElement = row[Locale.getDefault().language] ?: row.getValue("body")
        val type = row["type"]?.jsonPrimitive?.content?.toMediaType() ?: return body.toString().toResponseBody(JSON)
        val text = body.jsonPrimitive.content
        return if (text.startsWith(BYTES)) Base64.getDecoder().decode(text.removePrefix(BYTES)).toResponseBody(type) else text.toResponseBody(type)
    }

    private fun line(request: Request): JsonObject {
        val written = request.body?.let { body -> Buffer().also(body::writeTo).readUtf8() }.orEmpty()
        return JsonObject(
            mapOf(
                "method" to JsonPrimitive(request.method),
                "path" to JsonPrimitive("/" + request.url.pathSegments.joinToString("/")),
                "query" to JsonPrimitive(request.url.encodedQuery),
                "request" to if (written.isEmpty()) JsonNull else runCatching { Json.parseToJsonElement(written) }.getOrElse { JsonPrimitive(written) },
            ),
        )
    }

    companion object {
        private const val MISSING = "written by port/reference.py import, or by tools/requests/generate.sh <iOS checkout> world"
        private const val BYTES = "base64:"
        private val JSON = "application/json".toMediaType()
        private val TIME = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d(:\d\d(\.\d+)?)?(Z|[+-]\d\d:?\d\d)?""")

        private fun text(capture: String, variant: CaptureVariant): String? {
            val folder = File(checkNotNull(System.getProperty("healthlog.hermetic")))
            val own = folder.resolve("captures/$capture/${variant.name}.json.gz")
            if (own.isFile) return GZIPInputStream(own.inputStream()).use { it.readBytes().decodeToString() }
            return folder.resolve("sweep.json").takeIf { it.isFile }?.readText()
        }

        /** Whether the answers have been written yet. */
        fun isThere(capture: String, variant: CaptureVariant): Boolean = text(capture, variant) != null

        /** `/api/labs?limit=5` or `POST /api/labs`: the same question whatever the order and the escapes of its parameters. */
        private fun sorted(question: String): String {
            val path = question.substringAfter(' ')
            return question.removeSuffix(path) + sorted("https://world$path".toHttpUrl())
        }

        private fun sorted(url: HttpUrl): String {
            val parameters = (0 until url.querySize).map { "${url.queryParameterName(it)}=${url.queryParameterValue(it).orEmpty()}" }
            return url.encodedPath + if (parameters.isEmpty()) "" else parameters.sorted().joinToString("&", prefix = "?")
        }
    }
}
