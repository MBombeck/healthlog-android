package dev.healthlog.android

import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.timeIntervalSince
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule

/**
 * Runs a flow of `tools/requests` in Kotlin against the answers iOS got. It has
 * to send the same requests, method, path, query, headers and body, and to say
 * the same things about the answers.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class ReplayTest {
    @get:Rule
    val server = TestServer()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val language = Locale.getDefault()
    private val said = mutableListOf<String>()

    /** When iOS ran the flow. The clock stands still at it. */
    protected var moment: Instant = Instant.EPOCH
        private set

    @Before
    fun prepareReplay() {
        Dispatchers.setMain(main)
        Locale.setDefault(Locale.US)
    }

    @After
    fun finishReplay() {
        HLClock.release()
        Locale.setDefault(language)
        Dispatchers.resetMain()
        main.close()
    }

    /** The one list of requests this app leaves out on purpose, by the page: the end of the path and the reason. */
    protected fun leftOut(page: String): Map<String, String> = File("../port/request-differences.tsv").readLines().drop(1).map { it.split('\t') }
        .filter { it[1] == page }.associate { (request, _, until, reason) -> request.substringAfterLast('}') to "$reason; until $until" }
        .also { check(it.isNotEmpty()) { "port/request-differences.tsv names nothing for $page" } }

    /** @param without paths that are left out on purpose, see [leftOut] */
    protected fun flow(
        name: String,
        signedIn: Boolean = true,
        without: Map<String, String> = emptyMap(),
        run: suspend (World, List<JsonObject>) -> Unit,
    ) = runBlocking {
        val text = checkNotNull(javaClass.getResource("/requests/$name.json")).readText()
        val recording = Json.parseToJsonElement(text).jsonObject
        val exchanges = recording.getValue("exchanges").jsonArray.map { archived(it.jsonObject) }
        moment = Instant.parse(recording.getValue("moment").jsonPrimitive.content)
        HLClock.hold(moment, ZoneId.of("Europe/Berlin"))
        val left = exchanges.toMutableList()
        server.answer = { request ->
            // The world of iOS answers by the address. The same one twice is answered in order.
            val match = synchronized(left) { left.firstOrNull { address(it) == address(request) }?.also { left.remove(it) } }
            if (match == null) Answer(599) else Answer(match.getValue("status").jsonPrimitive.int, bytes(match.getValue("response")))
        }
        val world = World(server, signedIn)
        withContext(Dispatchers.Main) { run(world, exchanges) }
        world.auth.revokeTask?.join()
        val wanted = exchanges.filter { exchange -> without.keys.none { exchange.getValue("path").jsonPrimitive.content.endsWith(it) } }
        val told = recording.getValue("said").jsonArray.joinToString("\n") { it.jsonPrimitive.content }
        assertEquals(told.replace(OutboxKind.deleteMedication.rawValue, OutboxKind.updateMedication.rawValue), said.joinToString("\n"))
        assertEquals(wanted.map(::expected).sorted().joinToString("\n"), server.requests.map(::sent).sorted().joinToString("\n"))
    }

    /** iOS archives with `DELETE`, this app with a change, see port/request-differences.tsv: the one recorded for it is turned into the other. */
    private fun archived(exchange: JsonObject): JsonObject {
        val id = medicationPath.matchEntire(exchange.getValue("path").jsonPrimitive.content)?.groupValues?.get(1)
        if (id == null || exchange.getValue("method").jsonPrimitive.content != "DELETE") return exchange
        val change = buildMap {
            put("method", JsonPrimitive("PUT"))
            put("body", JsonObject(mapOf("active" to JsonPrimitive(false))))
            put("headers", JsonObject(exchange.getValue("headers").jsonObject + mapOf("Content-Type" to JsonPrimitive("application/json"), "Idempotency-Key" to JsonPrimitive("*"))))
            if (exchange.getValue("status").jsonPrimitive.int == 200) {
                put("response", Json.parseToJsonElement("""{"data":{"id":"$id","name":"Archived","dose":"1 mg","active":false,"schedules":[]},"error":null}"""))
            }
        }
        return JsonObject(exchange + change)
    }

    protected fun JsonObject.body(name: String): String = getValue("body").jsonObject.getValue(name).jsonPrimitive.content

    /** `"\(value)"` */
    protected fun say(vararg values: Any) {
        said += values.joinToString("|") { if (it is Double) it.swiftDescription() else it.toString() }
    }

    protected fun wire(date: Instant?): String = date?.let(::iso8601) ?: "-"

    private fun bytes(response: JsonElement): String = when (response) {
        is JsonNull -> ""
        is JsonPrimitive -> response.content
        else -> response.toString()
    }

    private fun address(exchange: JsonObject): String {
        val query = exchange.getValue("query").jsonArray.joinToString("&") { item ->
            item.jsonArray.joinToString("=") { relative(it.jsonPrimitive.content) }
        }
        return "${exchange.getValue("method").jsonPrimitive.content} ${exchange.getValue("path").jsonPrimitive.content}?$query"
    }

    private fun address(request: RecordedRequest): String {
        val url = request.url
        val query = (0 until url.querySize).joinToString("&") { index ->
            val name = url.queryParameterName(index)
            // Random on every run, like the keys below.
            "$name=${if (name == "code_challenge") "*" else relative(url.queryParameterValue(index).orEmpty())}"
        }
        return "${request.method} ${url.encodedPath}?$query"
    }

    private fun expected(exchange: JsonObject): String {
        val headers = exchange.getValue("headers").jsonObject.map { (name, value) -> name.lowercase() to value.jsonPrimitive.content }
        return line(address(exchange), headers, exchange.getValue("body"))
    }

    private fun sent(request: RecordedRequest): String {
        val headers = request.headers.map { (name, value) -> name.lowercase() to value }.filter { it.first !in transport }
            .map { (name, value) -> name to if (name == "idempotency-key" && value != fixedKey && value.isNotEmpty()) "*" else value }
        val body = request.body?.utf8().orEmpty()
        return line(address(request), headers, if (body.isEmpty()) JsonNull else Json.parseToJsonElement(body))
    }

    private fun line(address: String, headers: List<Pair<String, String>>, body: JsonElement): String =
        "$address\n    ${headers.sortedBy { it.first }.joinToString { "${it.first}: ${it.second}" }}\n    ${canonical(body)}"

    /** One text for equal contents: keys in order, 1 and 1.0 the same, and every random key an asterisk. */
    private fun canonical(element: JsonElement): String = when (element) {
        is JsonObject -> element.toSortedMap().entries.joinToString(",", "{", "}") { (name, value) ->
            val isRandomKey = name == "idempotencyKey" && (value as? JsonPrimitive)?.content != fixedKey
            "$name:${if (isRandomKey) "*" else canonical(value)}"
        }
        is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
        is JsonNull -> "null"
        is JsonPrimitive ->
            if (element.isString) "\"${relative(element.content)}\"" else element.content.toDoubleOrNull()?.toString() ?: element.content
    }

    /** iOS cannot hold its clock. A time up to a minute after the moment, or whole days before that, is the same as "now". */
    private fun relative(text: String): String {
        if (!text.endsWith("Z")) return text
        val seconds = iso8601WithFractional(text)?.timeIntervalSince(moment) ?: return text
        val days = floor(seconds / 86_400)
        return if (seconds - days * 86_400 < 60) "now${days.toInt()}d" else text
    }

    protected companion object {
        private val medicationPath = Regex("/api/medications/([^/]+)")
        const val fixedKey = "00000000-0000-4000-8000-000000000001"

        /** What the connection adds. Which app is calling differs on purpose, see `APIClientTest`. */
        private val transport = setOf("host", "connection", "accept-encoding", "content-length", "user-agent")
    }
}
