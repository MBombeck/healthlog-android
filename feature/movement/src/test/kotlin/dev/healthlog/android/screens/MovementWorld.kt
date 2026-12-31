package dev.healthlog.android.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** The page behind [route] on the stack of the More tab, as the shell puts it together. */
@Composable
fun MovementStack(world: MovementWorld, route: Any, root: (@Composable (MutableList<Any>) -> Unit)? = null) = Box {
    val path = world.container.appRouter.morePath
    val openMetric: (MetricKind) -> Unit = {
        world.openedMetrics += it
        path += it
    }
    NavigationStack(
        path,
        root = { if (root == null) MovementDestinations(route, world.container, path, openMetric) else root(path) },
        destination = {
            when {
                // The page of a measure belongs to another module.
                it is MetricKind -> Text(it.rawValue)
                isMovementRoute(it) -> MovementDestinations(it, world.container, path, openMetric)
            }
        },
    )
}

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String) {
    override fun toString(): String = "$method $path"
}

/** A server with an invented account around Monday, 30 November 2026, 10:41 in Berlin. The real container talks to it; only the wire is cut. */
class MovementWorld(
    mode: Mode = Mode.filled,
    features: List<ServerFeatureKey> = ServerFeatureKey.entries,
    private val units: String = "metric",
    private val nutrition: Boolean = true,
) {
    enum class Mode { filled, empty, broken, silent }

    @Volatile
    var mode = mode

    /** Answers that come before the usual ones, by "METHOD /path". */
    val overrides = ConcurrentHashMap<String, Pair<Int, String>>()
    val asked = CopyOnWriteArrayList<Asked>()
    val openedMetrics = mutableListOf<MetricKind>()

    /** Holds the answer to a deletion back until it is counted down. */
    @Volatile
    var deletion: CountDownLatch? = null

    private val never = CountDownLatch(1)
    private val defaults = remembered.apply { keys.forEach { set(null, forKey = it) } }

    val container: AppContainer = run {
        UserDefaults.standard = defaults
        AppContainer(
            environment = AppEnvironment(baseURL = checkNotNull(url("https://healthlog.test")), bundleID = "dev.healthlog.app", appVersion = "1.8.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(
                    KeychainKey.serverURL to "https://healthlog.test",
                    KeychainKey.deviceID to "device-1",
                    KeychainKey.authToken to "bearer-1",
                    KeychainKey.refreshToken to "refresh-1",
                    KeychainKey.userID to "user-1",
                ),
            ),
            defaults = defaults,
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(ApplicationProvider.getApplicationContext(), PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(ApplicationProvider.getApplicationContext()) },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        )
    }

    /** Lets the requests of [Mode.silent] go. */
    fun close() {
        never.countDown()
        deletion?.countDown()
        ServerFeatureMirror.shared.store(null)
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val path = request.url.encodedPath
        asked += Asked(request.method, path + (request.url.encodedQuery?.let { "?$it" } ?: ""), body)
        val mode = if (path == "/api/workouts" && request.url.queryParameter("offset") != "0") nextPage else mode
        if (mode == Mode.silent && path != ME) never.await()
        if (request.method == "DELETE") deletion?.await()
        val (status, answer) = overrides["${request.method} $path"] ?: when {
            path == ME -> 200 to """{"data":$account,"error":null}"""
            mode == Mode.broken -> 500 to """{"data":null,"error":"down"}"""
            else -> data(request.method, path, body) { request.url.queryParameter(it) }?.let { 200 to """{"data":$it,"error":null}""" } ?: (404 to """{"data":null,"error":"not found"}""")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }

    private fun data(method: String, path: String, body: String, query: (String) -> String?): String? = when {
        method == "PATCH" && path == "/api/nutrients/targets" -> body
        method == "PUT" && path == LAYOUT -> """{"lists":{"workouts":{"summary":${!body.contains("\"summary\":false")},"summaryMeasure":"steps"}}}"""
        method == "DELETE" -> """{"deleted":true}"""
        method != "GET" -> "{}"
        mode == Mode.empty -> nothing[path]
        path == "/api/workouts" -> list(query("sportType"), query("offset")?.toInt() ?: 0, query("limit")?.toInt() ?: 50)
        path.startsWith("/api/workouts/") -> details[path.removePrefix("/api/workouts/")]
        path == LAYOUT -> """{"lists":{"workouts":{"summary":true,"summaryMeasure":"steps"}}}"""
        path == "/api/activity/calendar" ->
            """{"start":"2026-11-01","available":{"steps":true,"activeMinutes":true,"load":true},"summary":{"steps":{"value":214380,"change":0.12},"activeMinutes":{"value":860,"change":-0.08},"load":{"value":54,"change":null}}}"""
        path == "/api/nutrients" -> nutrients
        path == "/api/nutrients/daily" -> daily(query("nutrient").orEmpty())
        path == "/api/nutrients/targets" -> """{"targets":{"magnesium":{"value":380,"direction":"target"}}}"""
        path == "/api/nutrients/energy-balance" -> energy
        path == "/api/personal-records" -> records
        path == "/api/gamification/achievements" -> achievements
        path == "/api/measurements/series" -> series(query("kind").orEmpty(), query("days")?.toInt() ?: 90)
        else -> null
    }

    private val nothing = mapOf(
        "/api/workouts" to """{"workouts":[],"meta":{"total":0,"limit":50,"offset":0,"droppedDuplicates":0},"sports":[],"sources":[]}""",
        "/api/nutrients" to """{"windowDays":90,"nutrients":[]}""",
        "/api/nutrients/energy-balance" to """{"windowDays":30,"days":[],"summary":{"daysWithBalance":0},"estimateGaps":[]}""",
        "/api/nutrients/targets" to """{"targets":{}}""",
        "/api/personal-records" to "[]",
        "/api/gamification/achievements" to "[]",
    )

    // Workouts.

    private fun workout(id: String, sport: String, start: String, minutes: Int, source: String, metres: Int? = null, kcal: Int? = null, heart: Int? = null, extra: String = "") =
        """{"id":"$id","sportType":"$sport","startedAt":"$start","endedAt":"${java.time.Instant.parse(start).plusSeconds(minutes * 60L)}","durationSec":${minutes * 60},"distanceM":$metres,"activeEnergyKcal":$kcal,"avgHr":$heart,"maxHr":${heart?.plus(28)},"source":"$source","externalId":"$id"$extra}"""

    /** A round by a lake that is not there. */
    private val round = (0..60).joinToString(",") { "[${10.0 + 0.008 * cos(2 * PI * it / 60) + 0.001 * sin(it.toDouble())},${50.0 + 0.004 * sin(2 * PI * it / 60)}]" }
    private val beats = (0..90).joinToString(",") { """{"tSec":${it * 30},"mean":${128 + 22 * sin(it / 9.0) + it / 6},"min":${120 + it / 6},"max":${160 + it / 10}}""" }
    private val runExtra = ""","stepCount":7420,"elevationM":64,"canonicalId":"run","route":{"geometry":{"type":"LineString","coordinates":[$round]}},
        "hrSeries":{"source":"workout_series","bucketSec":30,"envelope":false,"points":[$beats]},
        "zones":{"model":"tanaka","hrMax":184,"zones":[{"zone":1,"lowBpm":92,"highBpm":110,"seconds":180},{"zone":2,"lowBpm":110,"highBpm":129,"seconds":660},{"zone":3,"lowBpm":129,"highBpm":147,"seconds":1080},{"zone":4,"lowBpm":147,"highBpm":166,"seconds":600},{"zone":5,"lowBpm":166,"highBpm":null,"seconds":180}]},
        "splits":[{"km":1,"durationSec":338,"paceSecPerKm":338},{"km":2,"durationSec":331,"paceSecPerKm":331},{"km":3,"durationSec":327,"paceSecPerKm":327},{"km":4,"durationSec":334,"paceSecPerKm":334},{"km":5,"durationSec":319,"paceSecPerKm":319}],
        "sportContext":{"count":24,"avgDurationSec":2520,"avgDistanceM":7600,"avgAvgHr":146},
        "performance":{"strain":12.4,"aerobicTrainingEffect":3.2,"anaerobicTrainingEffect":1.4,"trainingLoad":142,"recoveryTimeMin":1080,"sweatLossMl":650,"avgPowerW":278,"avgVerticalOscillationMm":84,"avgGroundContactTimeMs":246,"avgGroundContactBalancePct":49.5}"""

    val run = workout("run", "running", "2026-11-29T08:10:00Z", 45, "APPLE_HEALTH", 8240, 612, 148)
    private val rows = listOf(
        "running" to run,
        "strength" to workout("strength", "strength", "2026-11-28T17:30:00Z", 52, "GARMIN", kcal = 318, heart = 118),
        "cycling" to workout("ride", "cycling", "2026-11-26T15:05:00Z", 74, "WITHINGS", 26400, 540, 131),
        "yoga" to workout("yoga", "yoga", "2026-11-24T18:00:00Z", 30, "MANUAL"),
        "walking" to workout("walk", "walking", "2026-11-23T11:20:00Z", 38, "APPLE_HEALTH", 3150, 164, 96),
        "running" to workout("run-2", "running", "2026-11-21T08:30:00Z", 33, "APPLE_HEALTH", 6010, 430, 151),
        "swimming" to workout("swim", "swimming", "2026-11-19T06:45:00Z", 40, "GARMIN", 1500, 380, 126),
        "hiking" to workout("hike", "hiking", "2026-11-15T09:00:00Z", 185, "APPLE_HEALTH", 11800, 1240, 112),
    )
    private val details = mapOf("run" to workout("run", "running", "2026-11-29T08:10:00Z", 45, "APPLE_HEALTH", 8240, 612, 148, runExtra)) +
        rows.drop(1).associate { (_, row) -> Regex("\"id\":\"([^\"]+)\"").find(row)!!.groupValues[1] to row }

    /** The list says there are more rows than it holds, so its end asks for a page. */
    @Volatile
    var total: Int? = null

    /** What happens to the page after the first. */
    @Volatile
    var nextPage: Mode = Mode.filled

    private fun list(sport: String?, offset: Int, limit: Int): String {
        val deleted = asked.filter { it.method == "DELETE" }.map { it.path.substringAfterLast('/') }
        val held = rows.filter { sport == null || it.first == sport }.map { it.second }.filter { row -> deleted.none { "\"id\":\"$it\"" in row } }
        val vocabulary = if (offset > 0) {
            ""
        } else {
            ""","sports":[{"sportType":"running","count":2},{"sportType":"strength","count":1},{"sportType":"cycling","count":1},{"sportType":"yoga","count":1}],"sources":["APPLE_HEALTH","GARMIN","WITHINGS","MANUAL"]"""
        }
        return """{"workouts":[${held.drop(offset).take(limit).joinToString(",")}],"meta":{"total":${total ?: held.size},"limit":$limit,"offset":$offset,"droppedDuplicates":0}$vocabulary}"""
    }

    // Nutrition.

    private fun nutrient(code: String, unit: String, amount: Double, days: Int, extra: String = "") =
        """{"nutrient":"$code","unit":"$unit","latestDay":"2026-11-29","latestAmount":$amount,"daysWithData":$days$extra}"""

    private val limit = """"upperLimit":{"value":250,"unit":"mg","scope":"supplemental","form":"magnesium_salts","source":"EFSA 2006"}"""
    private val parts = """{"APPLE_HEALTH":212,"SUPPLEMENT":300}"""
    private val nutrients = listOf(
        nutrient("water", "ml", 1850.0, 28),
        nutrient("energy", "kcal", 2140.0, 26),
        nutrient("protein", "g", 96.0, 26),
        nutrient("carbohydrates", "g", 238.0, 26),
        nutrient("fat", "g", 74.0, 26),
        nutrient("vitamin_c", "mg", 112.0, 20),
        nutrient("vitamin_b12", "µg", 4.25, 18),
        nutrient("magnesium", "mg", 512.0, 24, ""","latestBySource":$parts,$limit,"latestAboveUpperLimit":true"""),
        nutrient("iron", "mg", 11.4, 19),
        nutrient("caffeine", "mg", 180.0, 27),
        nutrient("green_tea_extract", "mg", 40.0, 3, ""","label":"Grüntee-Extrakt""""),
    ).joinToString(",", """{"windowDays":90,"nutrients":[""", "]}")

    private fun daily(code: String): String {
        val today = LocalDate.of(2026, 11, 30)
        val days = (29 downTo 0).joinToString(",") {
            val amount = if (it % 6 == 4 || it == 0) 0 else 330 + (it * 37) % 110
            val sources = if (it == 1) ""","bySource":$parts,"aboveUpperLimit":true""" else ""
            """{"day":"${today.minusDays(it.toLong())}","amount":${if (it == 1) 512 else amount}$sources}"""
        }
        val (unit, extra) = when (code) {
            "magnesium" -> "mg" to """,$limit,"reference":{"kind":"AI","direction":"target","value":350,"source":"EFSA 2015"},"personalTarget":{"value":380,"direction":"target"}"""
            "caffeine" -> "mg" to ""","reference":{"kind":"safeLevel","direction":"upperGuidance","value":400,"source":"EFSA 2015"}"""
            else -> "mg" to ""
        }
        return """{"nutrient":"$code","unit":"$unit","windowDays":30,"days":[$days]$extra}"""
    }

    private val energy = run {
        val today = LocalDate.of(2026, 11, 30)
        val days = (13 downTo 0).joinToString(",") {
            val day = today.minusDays(it.toLong())
            when (it) {
                0 -> """{"day":"$day","intakeKcal":620,"restingKcal":1650,"restingEstimated":false,"activeKcal":90,"expenditureKcal":1740,"balanceKcal":-1120,"trendKcal":null,"partial":true}"""
                4 -> """{"day":"$day","intakeKcal":null,"restingKcal":1650,"restingEstimated":false,"activeKcal":300,"expenditureKcal":1950,"balanceKcal":null,"trendKcal":null,"partial":false}"""
                else -> {
                    val eaten = 2000 + (it * 131) % 420
                    val active = 350 + (it * 57) % 260
                    """{"day":"$day","intakeKcal":$eaten,"restingKcal":1650,"restingEstimated":${it == 2},"activeKcal":$active,"expenditureKcal":${1650 + active},"balanceKcal":${eaten - 1650 - active},"trendKcal":${-40 - it * 6},"partial":false}"""
                }
            }
        }
        """{"windowDays":30,"days":[$days],"summary":{"daysWithBalance":12,"meanIntakeKcal":2190,"meanExpenditureKcal":2130,"meanBalanceKcal":60},"estimateGaps":[]}"""
    }

    // Records and badges.

    private fun record(id: String, type: String, value: Double, unit: String, at: String, direction: String = "MAX", extra: String = "") =
        """{"id":"$id","userId":"user-1","metricType":"$type","metricSlot":null,"direction":"$direction","value":$value,"unit":"$unit","achievedAt":"$at","sourceMeasurementId":null,"source":"SERVER","externalId":null,"createdAt":"$at"$extra}"""

    private val records = listOf(
        record("rhr", "RESTING_HEART_RATE", 52.0, "bpm", "2026-11-27T06:00:00Z", "MIN", ""","benchmark":{"low":55,"high":72,"unit":"bpm","source":"norm-1","sourceLabel":"Beispielnorm 2020"}"""),
        record("rhr-old", "RESTING_HEART_RATE", 55.0, "bpm", "2026-08-02T06:00:00Z", "MIN"),
        record("weight", "WEIGHT", 72.4, "kg", "2026-11-24T06:30:00Z", "MIN"),
        record("weight-old", "WEIGHT", 74.0, "kg", "2026-09-10T06:30:00Z", "MIN"),
        record("vo2", "VO2_MAX", 44.6, "mL/(kg·min)", "2026-11-12T07:00:00Z", extra = ""","benchmark":{"low":34,"high":42,"unit":"mL/(kg·min)","source":"norm-2","sourceLabel":"Beispielnorm 2021"}"""),
        record("sleep", "SLEEP_DURATION", 9.2, "h", "2026-10-04T07:00:00Z"),
    ).joinToString(",", "[", "]")

    private fun series(kind: String, days: Int): String {
        fun value(it: Int) = when (kind) {
            "steps" -> if (it in 3..16) 11_200.0 + (it * 733) % 5_400 else 5_800.0 + (it * 911) % 3_600
            "weight" -> 72.4 + it * 0.02 + (it % 5) * 0.2
            else -> 60 + 6 * sin(it / 4.0)
        }
        val points = (minOf(days, 120) - 1 downTo 0).map { ScreenCapture.MOMENT.minusSeconds(it * 86_400L + 7_200) to value(it) }
        return """{"kind":"$kind","unit":"${if (kind == "steps") "steps" else "bpm"}","points":[${points.joinToString(",") { (at, value) -> """{"id":"p-$at","at":"$at","value":$value}""" }}],
            "stats":{"mean":${points.map { it.second }.average()},"min":${points.minOf { it.second }},"max":${points.maxOf { it.second }},"stdDev":1.1,"count":${points.size}}}"""
    }

    private fun badge(id: String, title: String, text: String, icon: String, earned: String? = null, progress: Double = if (earned == null) 0.0 else 1.0, extra: String = "") =
        """{"id":"$id","key":"$id","title":"$title","description":"$text","iconName":"$icon","unlocked":${earned != null},"unlockedAt":${earned?.let { "\"$it\"" }},"progress":$progress$extra}"""

    private val achievements = listOf(
        badge("intake-total-50", "Fester Rhythmus", "50 Einnahmen erfasst.", "Pill", "2026-05-27T08:00:00Z", extra = ""","current":50,"target":50,"format":"count""""),
        badge("login-streak-7", "Eine Woche dabei", "An sieben Tagen in Folge angemeldet.", "Flame", "2026-06-12T08:00:00Z"),
        badge("passkey-created-1", "Schlüssel statt Passwort", "Einen Passkey angelegt.", "KeyRound", "2026-06-13T08:00:00Z"),
        badge("bp-green-30", "Ruhiger Druck", "30 Tage im Zielbereich.", "HeartPulse", progress = 0.6, extra = ""","current":18,"target":30,"format":"days""""),
        badge("compliance-80-30", "Zuverlässig", "30 Tage mindestens 80 Prozent.", "Target", progress = 0.42, extra = ""","current":34,"target":80,"format":"percent""""),
        badge("intake-total-150", "Einhundertfünfzig", "150 Einnahmen erfasst.", "Pill", progress = 0.5, extra = ""","current":75,"target":150,"format":"count""""),
        badge("hidden-night-owl", "achievements.hiddenCard.title", "achievements.hiddenCard.description", "HelpCircle", extra = ""","isHidden":true,"points":25"""),
    ).joinToString(",", "[", "]")

    private val account =
        """{"unitPreference":"$units","locale":"de","timezone":"Europe/Berlin","modules":{"workouts":true,"nutrients":$nutrition,"achievements":true}}"""

    init {
        KnownServerVersion.record(ServerVersionInfo("1.51.0", features = features.map { it.rawValue }), defaults)
        ServerFeatureKeys.record(features.map { it.rawValue }, defaults)
        runBlocking {
            // Without a session the stores ask for nothing.
            container.authStore.bootstrap()
            container.moduleGate.load()
        }
    }

    private companion object {
        /** One for all worlds: a page watches the store it saw first. */
        val remembered = InMemoryUserDefaults()
        const val ME = "/api/auth/me"
        const val LAYOUT = "/api/settings/module-list-layout"
    }
}
