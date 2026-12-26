package dev.healthlog.android

import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.stores.letGoOfMain
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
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
        letGoOfMain()
        main.close()
    }

    /** The one list of requests this app leaves out on purpose, by the page: the end of the path and the reason. */
    protected fun leftOut(page: String): Map<String, String> = File("../port/request-differences.tsv").readLines().drop(1).map { it.split('\t') }
        .filter { it[1] == page }.associate { (request, _, until, reason) -> request.substringAfterLast('}') to "$reason; until $until" }
        .also { check(it.isNotEmpty()) { "port/request-differences.tsv names nothing for $page" } }

    /**
     * @param without paths that are left out on purpose, see [leftOut]
     * @param replaced requests a later iOS sends another way, named in port/request-differences.tsv
     * @param bySlot a dose goes out by its slot where iOS names its row, see [bySlot]
     * @param looksAt the rows of the history this app reads before it changes one, see port/request-differences.tsv; iOS does not
     * @param said what the recording says, put right where [bySlot] makes a difference
     */
    protected fun flow(
        name: String,
        signedIn: Boolean = true,
        without: Map<String, String> = emptyMap(),
        replaced: (JsonObject) -> Boolean = { false },
        bySlot: Boolean = false,
        looksAt: (() -> String)? = null,
        said: (List<String>) -> List<String> = { it },
        folder: String = "requests",
        run: suspend (World, List<JsonObject>) -> Unit,
    ) = runBlocking {
        val text = checkNotNull(javaClass.getResource("/$folder/$name.json")).readText()
        val recording = Json.parseToJsonElement(text).jsonObject
        val exchanges = recording.getValue("exchanges").jsonArray.map { withHoursBeside(archived(it.jsonObject)) }.let(::withoutLooks).let { if (bySlot) bySlot(it) else it }
        moment = Instant.parse(recording.getValue("moment").jsonPrimitive.content)
        HLClock.hold(moment, zone)
        val left = exchanges.toMutableList()
        fun looks(request: RecordedRequest) = looksAt != null && request.method == "GET" && request.url.queryParameter("limit") == "200"
        server.answer = answer@{ request ->
            if (looks(request)) return@answer Answer.data("""{"events":${looksAt?.invoke()},"meta":{}}""")
            // The world of iOS answers by the address. The same one twice is answered in order.
            val match = synchronized(left) { left.firstOrNull { address(it) == address(request) }?.also { left.remove(it) } }
            if (match == null) {
                Answer(599, """{"data":null,"error":"not in the recording: ${address(request)}"}""")
            } else {
                val body = bytes(match.getValue("response"))
                val headers = if (body.startsWith("%PDF")) mapOf("Content-Type" to "application/pdf") else emptyMap()
                Answer(match.getValue("status").jsonPrimitive.int, body, headers)
            }
        }
        val world = World(server, signedIn)
        withContext(Dispatchers.Main) { run(world, exchanges) }
        world.auth.revokeTask?.join()
        assertEquals("nothing is replaced for nothing", exchanges.any(replaced), exchanges.any(replaced) && left.any(replaced))
        val wanted = exchanges.filterNot(replaced).filter { exchange -> without.keys.none { exchange.getValue("path").jsonPrimitive.content.endsWith(it) } }
        val saidThere = said(recording.getValue("said").jsonArray.map { it.jsonPrimitive.content })
        val told = saidThere.joinToString("\n").replace(OutboxKind.deleteMedication.rawValue, OutboxKind.updateMedication.rawValue)
        assertEquals(told, this@ReplayTest.said.joinToString("\n"))
        assertEquals(wanted.map(::expected).sorted().joinToString("\n"), server.requests.filterNot(::looks).map(::sent).sorted().joinToString("\n"))
        assertEquals("it looked", looksAt != null, server.requests.any(::looks))
    }

    /**
     * Since 1.8.0 iOS reads before every skip whether the dose was taken
     * meanwhile. Here the server refuses such a skip, or the history of the row
     * is read, see [looksAt] and port/request-differences.tsv.
     */
    private fun withoutLooks(exchanges: List<JsonObject>): List<JsonObject> = exchanges.filterIndexed { index, exchange ->
        val path = exchange.getValue("path").jsonPrimitive.content
        val query = exchange.getValue("query").jsonArray.map { it.jsonArray.joinToString("=") { part -> part.jsonPrimitive.content } }
        val isLook = path.endsWith("/dose-history") || (path == "/api/medications/intake" && query == listOf("scope=today"))
        !(isLook && exchanges.getOrNull(index + 1)?.let(::isSkip) == true)
    }

    private fun isSkip(exchange: JsonObject): Boolean {
        val body = exchange["body"] as? JsonObject ?: return false
        val entry = (body["entries"] as? JsonArray)?.firstOrNull() as? JsonObject ?: body
        return (entry["skipped"] as? JsonPrimitive)?.content == "true" || (entry["status"] as? JsonPrimitive)?.content == "skipped"
    }

    /**
     * The recording as this app has to ask it. iOS sends taken and skipped by the
     * id of a row, where the server writes over a dose recorded since; here both
     * name the slot, see port/request-differences.tsv. The slot is the one the
     * recorded answers give the row. "Open again", which iOS 1.7.0 sent and the
     * server never took, is the delete iOS 1.7.3 sends.
     */
    private fun bySlot(exchanges: List<JsonObject>): List<JsonObject> {
        val rows = exchanges.flatMap { exchange ->
            when (val data = (exchange["response"] as? JsonObject)?.get("data")) {
                is JsonArray -> data.filterIsInstance<JsonObject>()
                is JsonObject -> listOf(data)
                else -> emptyList()
            }
        }.filter { "medicationId" in it && "id" in it }.associateBy { it.getValue("id").jsonPrimitive.content }
        return exchanges.map { exchange ->
            val body = exchange["body"] as? JsonObject
            if (exchange.getValue("path").jsonPrimitive.content != "/api/medications/intake" || body == null) return@map exchange
            val status = body.getValue("status").jsonPrimitive.content
            if (status == "snoozed") return@map exchange
            val id = body.getValue("intakeId")
            val row = rows.getValue(id.jsonPrimitive.content)
            val medicationId = row.getValue("medicationId")
            if (status == "pending") {
                val headers = JsonObject(exchange.getValue("headers").jsonObject - setOf("Content-Type", "Idempotency-Key"))
                val path = "/api/medications/${medicationId.jsonPrimitive.content}/intake/${id.jsonPrimitive.content}"
                return@map JsonObject(
                    exchange + mapOf(
                        "method" to JsonPrimitive("DELETE"), "path" to JsonPrimitive(path), "body" to JsonNull, "headers" to headers,
                        "response" to Json.parseToJsonElement("""{"data":{"deleted":true},"error":null}"""),
                    ),
                )
            }
            val slot = checkNotNull(iso8601WithFractional((row["scheduledFor"] ?: row.getValue("scheduledAt")).jsonPrimitive.content))
            val entry = listOfNotNull(
                "medicationId" to medicationId,
                "scheduledFor" to JsonPrimitive(iso8601(slot)),
                body["takenAt"]?.takeIf { status == "taken" }?.let { "takenAt" to it },
                "skipped" to JsonPrimitive(status == "skipped"),
                "idempotencyKey" to exchange.getValue("headers").jsonObject.getValue("Idempotency-Key"),
                body["injectionSite"]?.let { "injectionSite" to it },
            ).toMap()
            val answer = if (exchange.getValue("status").jsonPrimitive.int == 200) {
                Json.parseToJsonElement("""{"data":{"entries":[{"index":0,"status":"updated","id":$id,"slotInstant":"$slot","syncVersion":4}]},"error":null}""")
            } else {
                exchange.getValue("response")
            }
            JsonObject(
                exchange + mapOf(
                    "path" to JsonPrimitive("/api/medications/intake/bulk"),
                    "body" to JsonObject(mapOf("entries" to JsonArray(listOf(JsonObject(entry))))),
                    "response" to answer,
                ),
            )
        }
    }

    /**
     * iOS ran the flows without asking what the server can do. Of all it could
     * say these name one thing: it refuses a second dose by itself. Without it
     * this app reads the history before every dose.
     */
    protected fun capabilities() = InMemoryUserDefaults().also { MedicationCapabilities.record(setOf(MedicationCapability.bulkAlreadyTaken), it) }

    protected fun repository(w: World) = MedicationsRepository(w.api, w.outbox, capabilityDefaults = capabilities())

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

    /** iOS 1.8.0 reads the doses of one day for the form, this app six hours more at both ends, see port/request-differences.tsv. */
    private fun withHoursBeside(exchange: JsonObject): JsonObject {
        if (!exchange.getValue("path").jsonPrimitive.content.endsWith("/dose-history")) return exchange
        val query = exchange.getValue("query").jsonArray.map { it.jsonArray.map { part -> part.jsonPrimitive.content } }
        val (from, to) = listOf("from", "to").map { name -> Instant.parse(query.firstOrNull { it[0] == name }?.get(1) ?: return exchange) }
        if (Duration.between(from, to).toHours() > 25) return exchange
        val wider = listOf("from" to from.minusSeconds(6 * 3600), "to" to to.plusSeconds(6 * 3600))
            .map { (name, at) -> JsonArray(listOf(JsonPrimitive(name), JsonPrimitive(iso8601(at)))) }
        return JsonObject(exchange + ("query" to JsonArray(wider)))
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
            .map { (name, value) -> name to if (name == "idempotency-key" && value != fixedKey && value.isNotEmpty()) "*" else withoutBoundary(value) }
        val body = request.body?.utf8().orEmpty()
        val sent = when {
            body.isEmpty() -> JsonNull
            body.startsWith("--") -> JsonPrimitive(withoutBoundary(body))
            else -> Json.parseToJsonElement(body)
        }
        return line(address(request), headers, sent)
    }

    /** The line between the parts of an upload is random. */
    private fun withoutBoundary(text: String): String = text.replace(boundary, "$1-*")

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

    /**
     * iOS cannot hold its clock. A time up to a minute after the moment, or whole
     * days before that, is the same as "now". Days of the calendar count as well:
     * one the clocks changed in is an hour longer or shorter.
     */
    private fun relative(text: String): String {
        if (!text.endsWith("Z")) return text
        val time = iso8601WithFractional(text) ?: return text
        val seconds = time.timeIntervalSince(moment)
        val days = floor(seconds / 86_400)
        if (seconds - days * 86_400 < 60) return "now${days.toInt()}d"
        val start = moment.atZone(zone)
        val onTheCalendar = ChronoUnit.DAYS.between(start.toLocalDate(), time.atZone(zone).toLocalDate())
        val late = time.timeIntervalSince(start.plusDays(onTheCalendar).toInstant())
        return if (late >= 0 && late < 60) "now${onTheCalendar}d" else text
    }

    protected companion object {
        private val zone: ZoneId = ZoneId.of("Europe/Berlin")
        private val medicationPath = Regex("/api/medications/([^/]+)")
        const val fixedKey = "00000000-0000-4000-8000-000000000001"
        private val boundary = Regex("(HLDocBoundary|HLLabReport)-[0-9A-F-]{36}")

        /** What the connection adds. Which app is calling differs on purpose, see `APIClientTest`. */
        private val transport = setOf("host", "connection", "accept-encoding", "content-length", "user-agent")
    }
}
