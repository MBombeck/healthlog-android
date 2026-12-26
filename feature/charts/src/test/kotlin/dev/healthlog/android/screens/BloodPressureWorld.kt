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
import java.time.Instant
import java.time.temporal.ChronoUnit
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * The invented record behind the captures of the blood pressure page: one
 * reading each morning, answered below the client, so the page runs through
 * the same repositories and stores as in the app.
 */
class BloodPressureWorld(
    private val readings: Readings = Readings.many,
    private val now: Instant = ScreenCapture.MOMENT,
    /** What else the server says it can do. */
    private val features: List<ServerFeatureKey> = emptyList(),
    /** Answers of further paths, asked first. */
    private val more: (path: String, query: (String) -> String?) -> String? = { _, _ -> null },
) {
    enum class Readings { many, one, none, unreachable }

    /** The answers of a path that differ from the usual ones. */
    val status = mutableMapOf<String, Int>()

    /** Every request, as `path?query`. */
    val requests = mutableListOf<String>()

    fun container(): AppContainer {
        UserDefaults.standard.set("1.51.0", forKey = KnownServerVersion.defaultsKey)
        UserDefaults.standard.set((features + ServerFeatureKey.chartContext).joinToString("\n") { it.rawValue }, forKey = ServerFeatureKeys.defaultsKey)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = "https://server.example"
        val rows = OutboxStore.makeInMemory(context, PlainOutboxPayloads())
        val shelf = SWRCache.makeInMemory(context)
        return AppContainer(
            environment = AppEnvironment(baseURL = url(server)!!, bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(KeychainKey.serverURL to server, KeychainKey.deviceID to "device-1", KeychainKey.authToken to "token", KeychainKey.userID to "user"),
            ),
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { onUpdate -> onUpdate(NetworkPath(true)) },
            openOutboxStore = { rows },
            openCache = { shelf },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        )
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        synchronized(requests) { requests += url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "") }
        val path = url.encodedPath.removePrefix("/api/")
        val extra = more(path, url::queryParameter)
        val body = when {
            readings == Readings.unreachable -> null
            extra != null -> extra
            path == "measurements/series" -> series(url.queryParameter("days")?.toInt() ?: 30)
            path == "measurements" && url.queryParameter("aggregate") != null -> partOfDay(url.queryParameter("type") == "BLOOD_PRESSURE_SYS")
            path == "measurements" -> list(systolic = url.queryParameter("type") == "BLOOD_PRESSURE_SYS")
            path == "measurements/blood-pressure/time-of-day" -> timeOfDay(url.queryParameter("days")?.toInt() ?: 30)
            path == "insights/comprehensive" -> digest()
            path == "insights/targets" -> """{"targets":[],"pageSummary":{"targetsMetThisWeek":0,"totalTargets":0}}"""
            path == "insights/coach-read" -> coachRead()
            path == "auth/me" -> """{"id":"user","ai":{"capabilities":{}}}"""
            path == "insights/context" -> context()
            path == "analytics/range" -> """{"delta":-3.4,"deltaPct":-2.7,"range":"30d","trend":"down","unit":"mmHg","windowDays":${days(url.queryParameter("range"))}}"""
            path == "insights/blood-pressure-status" -> """{"hasProvider":false,"text":null,"cached":false}"""
            else -> null
        }
        val code = status[path] ?: if (readings == Readings.unreachable) 503 else if (body == null) 404 else 200
        val json = if (code == 200) """{"data":$body,"error":null}""" else """{"data":null,"error":"refused"}"""
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }

    private fun days(range: String?) = when (range) {
        "7d" -> 7
        "1y" -> 365
        else -> 30
    }

    /** 30 readings, the newest first: a slow wave, the same on every run. */
    private fun reading(index: Int): Triple<Instant, Int, Int> {
        val at = now.truncatedTo(ChronoUnit.DAYS).plus(390, ChronoUnit.MINUTES).minus(index.toLong(), ChronoUnit.DAYS)
        return Triple(at, systolic[index % systolic.size], diastolic[index % diastolic.size])
    }

    private val count = when (readings) {
        Readings.many -> 400
        Readings.one -> 1
        Readings.none, Readings.unreachable -> 0
    }

    private fun series(days: Int): String {
        val hours = days == 1
        val step = if (days > 90) 7 else 1
        val rows = if (hours) {
            // One day: four readings within it.
            if (count < 2) emptyList() else (0 until 4).map { Triple(now.minus(it * 5L + 1, ChronoUnit.HOURS), systolic[it], diastolic[it]) }
        } else {
            (0 until minOf(days, count) step step).map(::reading)
        }
        val prefix = if (step > 1) "agg-w" else "p"
        val points = rows.reversed().joinToString(",") { (at, sys, dia) -> """{"id":"$prefix-$at","at":"$at","value":$sys,"secondary":$dia}""" }
        val values = rows.map { it.second.toDouble() }.ifEmpty { listOf(0.0) }
        return """{"kind":"bloodPressure","unit":"mmHg","points":[$points],
            "stats":{"mean":${values.average()},"min":${values.min()},"max":${values.max()},"stdDev":2.8,"count":${rows.size}},
            "change":{"from":126,"to":122,"delta":-4,"sentiment":"positive"},"direction":{"direction":"up-bad","basis":"personal_target"},
            "referenceLines":[
              {"value":120,"kind":"lower","source":"personal","appliesTo":"value","labelKey":"series.reference.targetLower","label":"Target"},
              {"value":129,"kind":"upper","source":"personal","appliesTo":"value","labelKey":"series.reference.targetUpper","label":"Target"},
              {"value":70,"kind":"lower","source":"personal","appliesTo":"secondary","labelKey":"series.reference.targetLower","label":"Target"},
              {"value":79,"kind":"upper","source":"personal","appliesTo":"secondary","labelKey":"series.reference.targetUpper","label":"Target"}]}"""
    }

    private fun list(systolic: Boolean): String {
        val type = if (systolic) "BLOOD_PRESSURE_SYS" else "BLOOD_PRESSURE_DIA"
        val rows = (0 until minOf(count, 60)).joinToString(",") { index ->
            val (at, sys, dia) = reading(index)
            """{"id":"$type-$index","userId":"user","type":"$type","value":${if (systolic) sys else dia},"unit":"mmHg","source":"MANUAL","measuredAt":"$at","createdAt":"$at","updatedAt":"$at"}"""
        }
        return """{"measurements":[$rows]}"""
    }

    private fun partOfDay(systolic: Boolean): String {
        val rows = (0 until 20).joinToString(",") { index ->
            val (at, sys, dia) = reading(index)
            """{"measuredAt":"${at.truncatedTo(ChronoUnit.DAYS)}","value":${if (systolic) sys + 4 else dia + 2}}"""
        }
        return """{"measurements":[$rows],"meta":{"partOfDay":"morning"}}"""
    }

    private fun timeOfDay(days: Int): String =
        if (count == 0) {
            """{"days":$days,"timeZone":"Europe/Berlin","minReadings":3,"readingCount":0,"parts":[],"morningEveningDifference":null}"""
        } else {
            """{"days":$days,"timeZone":"Europe/Berlin","minReadings":3,"readingCount":34,"parts":[
              {"part":"morning","startHour":4,"endHour":12,"readingCount":19,"systolic":128,"diastolic":82,"pulseReadingCount":19,"pulse":61},
              {"part":"midday","startHour":12,"endHour":18,"readingCount":2,"systolic":null,"diastolic":null,"pulseReadingCount":0,"pulse":null},
              {"part":"evening","startHour":18,"endHour":4,"readingCount":13,"systolic":122,"diastolic":79,"pulseReadingCount":13,"pulse":66}],
              "morningEveningDifference":{"systolic":6,"diastolic":3}}"""
        }

    private fun digest(): String {
        if (count < 2) return "{}"
        val cloud = (0 until 23).joinToString(",") { """{"weight":${72.4 + it % 7 * 0.3},"sysBP":${118 + it % 7 + it % 4}}""" }
        return """{"summaries":{"BLOOD_PRESSURE_SYS":{"count":47,"latest":120,"avg30":121.6,"avg30LastYear":126.4},"BLOOD_PRESSURE_DIA":{"count":47,"latest":75,"avg30":78.2}},
            "bpClassification":"high_normal","bpPctInTarget":72,"bpTargets":{"sysLow":120,"sysHigh":129,"diaLow":70,"diaHigh":79},
            "weightBpCorrelation":{"r":0.42,"strength":"moderat","n":23},"scatterData":[$cloud]}"""
    }

    private fun coachRead(): String = if (count < 2) {
        """{"baseline":null}"""
    } else {
        """{"baseline":{"low":117,"high":126,"latest":120,"latestDate":"2026-11-30","latestIsToday":true,"placement":"within"}}"""
    }

    private fun context(): String = """{"today":"2026-11-30",
        "medications":[
          {"id":"m1","medicationId":"med-1","kind":"start","date":"2026-11-06","estimated":false,"name":"Ramipril","dose":"5 mg","href":"/medications/med-1"},
          {"id":"m2","medicationId":"med-1","kind":"doseChange","date":"2026-11-23","estimated":false,"name":"Ramipril","dose":"10 mg","href":"/medications/med-1"}],
        "illnesses":[{"id":"i1","start":"2026-11-13","end":"2026-11-17","label":"Erkältung","href":"/illness/i1"}],
        "cyclePhases":[]}"""

    private companion object {
        val systolic = listOf(120, 118, 118, 120, 123, 125, 126, 125, 122, 120, 118, 118, 121, 123, 125, 126, 124, 121, 119, 118, 119, 122, 125, 126, 125, 122, 120, 118, 119, 122)
        val diastolic = listOf(75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76, 75, 78, 81, 81, 78, 76, 75, 77, 80, 81, 79, 76)
    }
}
