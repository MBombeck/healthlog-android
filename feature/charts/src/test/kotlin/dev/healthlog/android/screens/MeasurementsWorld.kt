package dev.healthlog.android.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** The invented record behind the lists, the forms and the metrics of a person's own, answered below the client. */
class MeasurementsWorld(
    state: State = State.many,
    features: String? = null,
    private val now: Instant = ScreenCapture.MOMENT,
    /** More readings than one page brings, and more values of the own metric. */
    private val isLong: Boolean = false,
    /** The nights of a sleep apnea device and the days of a phone, what server 1.51 names newly. */
    private val hasDevices: Boolean = false,
) {
    enum class State { many, none, refused, offline }

    var state = state
        private set
    private var networkChanged: (NetworkPath) -> Unit = {}

    /** The connection goes, what was read before stays on the phone. */
    fun goOffline() {
        state = State.offline
        networkChanged(NetworkPath(false))
    }

    /** `METHOD path body`, for every write. */
    val writes = mutableListOf<String>()

    /** The status of every write. */
    var writeStatus = 200

    /** The values of the own metric by id and time, the newest first, given out in pages. Null: the usual forty. */
    @Volatile
    var ownValues: List<Pair<String, Instant>>? = null

    /** Nights as the server gives them out: one with a nap, a day of naps alone, and one without. */
    @Volatile
    var hasNights = false

    /** The answer of the blood pressure week. */
    var week = """{"week":null}"""

    /** Signed in: without a session a store neither loads nor writes. */
    val container: AppContainer = container(features).also { runBlocking { it.authStore.bootstrap() } }

    private fun container(features: String?): AppContainer {
        UserDefaults.standard.set("1.51.0", forKey = KnownServerVersion.defaultsKey)
        UserDefaults.standard.set(features ?: ServerFeatureKey.chartContext.rawValue, forKey = ServerFeatureKeys.defaultsKey)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = "https://server.example"
        val rows = OutboxStore.makeInMemory(context, PlainOutboxPayloads())
        val shelf = SWRCache.makeInMemory(context)
        return AppContainer(
            environment = AppEnvironment(baseURL = url(server)!!, bundleID = "dev.healthlog.app", appVersion = "1.8.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(KeychainKey.serverURL to server, KeychainKey.deviceID to "device-1", KeychainKey.authToken to "token", KeychainKey.userID to "user"),
            ),
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { onUpdate ->
                networkChanged = onUpdate
                onUpdate(NetworkPath(state != State.offline))
            },
            openOutboxStore = { rows },
            openCache = { shelf },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        )
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (state == State.offline) throw IOException("no connection")
        val path = url.encodedPath.removePrefix("/api/")
        val write = request.method != "GET"
        val sent = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        if (write) synchronized(writes) { writes += "${request.method} $path $sent".trim() }
        val body = if (write) written(request.method, path, sent) else read(path, url)
        val code = if (write) writeStatus else if (state == State.refused) 503 else if (body == null) 404 else 200
        val json = if (code == 200) """{"data":$body,"error":null}""" else """{"data":null,"error":"refused"}"""
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").body(json.toResponseBody("application/json".toMediaType())).build()
    }

    private fun read(path: String, url: HttpUrl): String? = when {
        path == "measurements/series" -> series(url.queryParameter("kind") ?: url.queryParameter("type"), url.queryParameter("days")?.toInt() ?: 30)
        path == "measurements" -> list(url.queryParameter("type"), url.queryParameter("sourceEq"))
        path.startsWith("measurements/blood-pressure/home-week") -> week
        path == "auth/me" -> """{"id":"user","ai":{"capabilities":{}}}"""
        path == "custom-metrics" -> metrics()
        path == "custom-metrics/grip/entries" -> ownValues?.let { page(it, url) } ?: entries()
        path.startsWith("custom-metrics/") && path.endsWith("/entries") -> """{"entries":[],"meta":{"total":0,"limit":500,"offset":0}}"""
        "SUMMARIES" in url.toString().uppercase() || path.startsWith("analytics") || path.startsWith("insights") -> availability()
        else -> null
    }

    private fun written(method: String, path: String, sent: String): String {
        fun field(name: String) = Regex("\"$name\":(\"[^\"]*\"|[-0-9.E]+|null)").find(sent)?.groupValues?.get(1)
        if (method == "DELETE") return """{"deleted":true}"""
        val id = if (method == "POST") "new-${writes.size}" else path.substringAfterLast("/")
        return when {
            path.startsWith("custom-metrics") -> """{"id":"$id","customMetricId":"grip","name":${field("name") ?: "\"\""},"value":${field("value")},"unit":"kg","measuredAt":${field("measuredAt") ?: "\"\""}}"""
            else -> {
                val type = field("type") ?: "\"${typeOf(id)}\""
                """{"id":"$id","type":$type,"value":${field("value") ?: 0},"measuredAt":${field("measuredAt") ?: "\"$now\""},"source":"MANUAL","notes":${field("notes")}}"""
            }
        }
    }

    private fun typeOf(id: String) = rows.firstOrNull { it.id == id }?.type ?: "WEIGHT"

    private class Row(val id: String, val type: String, val value: Double, val at: Instant, val source: String = "MANUAL", val more: String = "")

    private fun ago(days: Long, hour: Int, minute: Int = 0) = now.truncatedTo(ChronoUnit.DAYS).minus(days, ChronoUnit.DAYS).plusSeconds(hour * 3600L + minute * 60L)

    /** Weight over four months, a blood pressure each morning, a watch, and one of each of some others. */
    private val rows: List<Row> = if (state != State.many) {
        emptyList()
    } else {
        buildList {
            for (day in 0L until if (isLong) 420L else 120L) {
                val value = 72.4 + (day % 7) * 0.3 + day * 0.02
                when {
                    day == 1L -> add(Row("w1", "WEIGHT", 72.62, ago(1, 6, 20), "APPLE_HEALTH", ""","externalSourceVersion":"com.withings.wiScaleNG|Body+","recordingMethod":"AUTOMATIC""""))
                    day == 2L -> add(Row("w2", "WEIGHT", 72.8, ago(2, 6, 10), more = ""","notes":"nach dem Sport","timeZone":"America/New_York""""))
                    else -> add(Row("w$day", "WEIGHT", value, ago(day, 6, 30), if (day % 9 == 4L) "WITHINGS" else "MANUAL"))
                }
            }
            for (day in 0L until 20L) {
                add(Row("sys-$day", "BLOOD_PRESSURE_SYS", 118.0 + day % 7, ago(day, 5, 45)))
                add(Row("dia-$day", "BLOOD_PRESSURE_DIA", 76.0 + day % 5, ago(day, 5, 45)))
            }
            for (second in 0L until 4L) add(Row("p$second", "PULSE", 61.0 + second, ago(0, 8, 12).plusSeconds(second * 10), "APPLE_HEALTH", ""","externalSourceVersion":"Watch7,1""""))
            add(Row("g1", "BLOOD_GLUCOSE", 97.0, ago(0, 6, 5), more = ""","glucoseContext":"FASTING""""))
            add(Row("g2", "BLOOD_GLUCOSE", 128.0, ago(1, 12, 40), more = ""","glucoseContext":"POSTPRANDIAL""""))
            add(Row("o1", "OXYGEN_SATURATION", 97.0, ago(3, 21)))
            add(Row("m1", "MUSCLE_MASS", 33.4, ago(4, 6, 30), "WITHINGS"))
            if (hasDevices) for (day in 0L until 6L) if (day != 2L) {
                add(Row("usage$day", "PAP_USAGE", 412.0 - day * 9, ago(day, 5, 50), "IMPORT"))
                add(Row("ahi$day", "PAP_AHI", 2.4 + day * 0.3, ago(day, 5, 50), "IMPORT"))
                add(Row("leak$day", "PAP_LEAK", 6.0 + day, ago(day, 5, 50), "IMPORT"))
                add(Row("pressure$day", "PAP_PRESSURE", 9.8, ago(day, 5, 50), "IMPORT"))
                add(Row("screen$day", "SCREEN_TIME", 184.0 + day * 11, ago(day, 5), "HEALTH_CONNECT"))
                add(Row("evening$day", "SCREEN_TIME_EVENING", 46.0, ago(day, 5), "HEALTH_CONNECT"))
                add(Row("unlocks$day", "PHONE_UNLOCKS", 61.0 + day, ago(day, 5), "HEALTH_CONNECT"))
            }
        }.sortedByDescending { it.at }
    }

    private val nights = listOf(
        Row("n1", "SLEEP_DURATION", 470.0, ago(0, 5, 40), "APPLE_HEALTH", ""","mainAsleepMinutes":430,"napCount":1,"napAsleepMinutes":40"""),
        Row("n2", "SLEEP_DURATION", 50.0, ago(1, 13, 10), "APPLE_HEALTH", ""","mainAsleepMinutes":null,"napCount":1,"napAsleepMinutes":50"""),
        Row("n3", "SLEEP_DURATION", 425.0, ago(2, 5, 30), "APPLE_HEALTH", ""","mainAsleepMinutes":425,"napCount":0,"napAsleepMinutes":0"""),
    )

    private fun list(type: String?, source: String?): String {
        val rows = if (hasNights) nights else rows
        val shown = rows.filter { (type == null || it.type == type) && (source == null || it.source == source) }
        return """{"measurements":[${shown.joinToString(",") { """{"id":"${it.id}","type":"${it.type}","value":${it.value},"measuredAt":"${it.at}","source":"${it.source}"${it.more}}""" }}],
            "meta":{"total":${shown.size},"limit":400,"offset":0}}"""
    }

    /** A day each, for the weight alone. */
    private fun series(kind: String?, days: Int): String? {
        val shown = rows.filter { it.type == "WEIGHT" && it.at > now.minus(days.toLong(), ChronoUnit.DAYS) }.reversed()
        if (kind?.uppercase() != "WEIGHT" || shown.isEmpty()) return null
        val values = shown.map { it.value }
        return """{"kind":"weight","unit":"kg","points":[${shown.joinToString(",") { """{"id":"${it.id}","at":"${it.at}","value":${it.value}}""" }}],
            "stats":{"mean":${values.average()},"min":${values.min()},"max":${values.max()},"stdDev":0.7,"count":${values.size}}}"""
    }

    private fun availability(): String {
        val counts = rows.groupingBy { it.type }.eachCount() + if (state == State.many) mapOf("SLEEP_DURATION" to 60, "HEART_RATE_VARIABILITY" to 90) else emptyMap()
        return """{"summaries":{${counts.entries.joinToString(",") { """"${it.key}":{"count":${it.value}}""" }}}}"""
    }

    private fun metrics(): String = if (state != State.many) {
        """{"customMetrics":[],"meta":{"total":0}}"""
    } else {
        """{"customMetrics":[
            {"id":"grip","name":"Griffkraft rechts","unit":"kg","targetLow":40,"targetHigh":60,"decimals":1,"description":"Mit dem Dynamometer, drei Versuche, der beste zählt.","correlationEnabled":true,
             "latest":{"value":47.5,"unit":"kg","measuredAt":"${ago(1, 17)}"},"entryCount":40},
            {"id":"ferritin","name":"Trinkmenge","unit":"l","targetLow":2,"latest":{"value":1.4,"unit":"l","measuredAt":"${ago(0, 7)}"},"entryCount":1},
            {"id":"empty","name":"Schulterbeweglichkeit","unit":"°","targetLow":120}],"meta":{"total":3}}"""
    }

    private fun page(values: List<Pair<String, Instant>>, url: HttpUrl): String {
        val offset = url.queryParameter("offset")!!.toInt()
        val limit = url.queryParameter("limit")!!.toInt()
        val rows = values.drop(offset).take(limit).joinToString(",") { (id, at) -> """{"id":"$id","customMetricId":"grip","value":47,"unit":"kg","measuredAt":"$at"}""" }
        return """{"entries":[$rows],"meta":{"total":${values.size},"limit":$limit,"offset":$offset}}"""
    }

    private fun entries(): String {
        val values = (0L until 40L).joinToString(",") {
            """{"id":"e$it","customMetricId":"grip","value":${47.5 - it % 6 * 1.75 + it % 4 * 0.5},"unit":"kg","measuredAt":"${ago(1 + it * 3, 17)}"${if (it == 1L) ""","note":"linke Hand verbunden"""" else ""}}"""
        }
        return """{"entries":[$values],"meta":{"total":${if (isLong) 620 else 40},"limit":500,"offset":0}}"""
    }
}
