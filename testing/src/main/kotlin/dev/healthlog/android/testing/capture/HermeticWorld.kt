package dev.healthlog.android.testing.capture

import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The server of the iOS UI tests. `testing/hermetic/<name>.json` holds every
 * answer their fixtures give, written by the Swift code itself
 * (`tools/requests/generate.sh <iOS> world`), so a capture of ours shows the
 * same person at the same moment as the capture of the iPhone it is compared with:
 *
 * ```
 * private val world = HermeticWorld()
 * @Test fun list() = capture("00-meds-top", world.moment, world.zone) { AuthenticatedShell(container(world.client)) }
 * ```
 *
 * A read the file does not hold gets the empty answer iOS gives and stands in
 * [unanswered]. The path belongs into tools/requests/questions.txt then.
 */
class HermeticWorld(name: String = "sweep") {
    private val world = Json.parseToJsonElement(file(name).readText()).jsonObject
    private val answers: Map<String, JsonObject> = world.getValue("answers").jsonObject.entries.associate { (question, answer) -> sorted(question) to answer.jsonObject }
    private val lists: Set<String> = world.getValue("lists").jsonArray.map { it.jsonPrimitive.content }.toSet()

    val moment: Instant = Instant.parse(world.getValue("moment").jsonPrimitive.content)
    val zone: ZoneId = ZoneId.of(world.getValue("zone").jsonPrimitive.content)

    /** What was asked and nobody knew. */
    val unanswered: MutableSet<String> = ConcurrentSkipListSet()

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

    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        underway.incrementAndGet()
        try {
            answer(chain)
        } finally {
            answered.incrementAndGet()
            underway.decrementAndGet()
        }
    }.build()

    /** Leaves [unanswered] beside the captures of [name]. */
    fun report(name: String) {
        if (unanswered.isEmpty()) return
        val target = File("build/outputs/captures/$name/probe/unanswered.txt")
        target.parentFile?.mkdirs()
        target.writeText(unanswered.joinToString("\n", postfix = "\n"))
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val question = path + (request.url.encodedQuery?.let { "?$it" } ?: "")
        val row = if (request.method == "GET") answers[sorted(question)] ?: answers[path] else null
        if (row == null && path !in lists) unanswered += "${request.method} $question"
        val body: JsonElement? = row?.let { it[Locale.getDefault().language] ?: it.getValue("body") }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("")
            .code(row?.getValue("status")?.jsonPrimitive?.int ?: 200)
            .body((body?.toString() ?: if (path in lists) "[]" else "{}").toResponseBody("application/json".toMediaType()))
            .build()
    }

    /** The same question whatever the order of its parameters. */
    private fun sorted(question: String): String {
        val (path, query) = question.split("?", limit = 2).let { it[0] to it.getOrNull(1) }
        return if (query == null) path else "$path?${query.split("&").sorted().joinToString("&")}"
    }

    companion object {
        private fun file(name: String) = File(checkNotNull(System.getProperty("healthlog.hermetic")), "$name.json")

        /** Whether the answers have been written yet: `tools/requests/generate.sh <iOS checkout> world`. */
        fun isThere(name: String = "sweep"): Boolean = file(name).isFile
    }
}
