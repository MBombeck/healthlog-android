package dev.healthlog.android.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.models.mentalhealth.QuestionnaireWordingCatalog
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.screens.insights.InsightsMoodPage
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.WellbeingRoute
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** One page of this module on a stack, the page of the mood without a [route], with the undo at the foot, as the shell puts it together. */
@Composable
fun WellbeingStack(container: AppContainer, route: WellbeingRoute?, onFillInBrowser: () -> Unit = {}) = Box {
    val path = container.appRouter.insightsPath
    NavigationStack(
        path,
        root = {
            if (route != null) {
                WellbeingDestinations(route, container, { path += it }, onFillInBrowser)
            } else {
                InsightsMoodPage(container, LocalDismiss.current, onShowFullHistory = { path += WellbeingRoute.moodHistory }, onLogMood = { container.appRouter.requestMoodQuickEntry() }, onCustomize = {})
            }
        },
        destination = { WellbeingDestinations(it, container, { next -> path += next }, onFillInBrowser) },
    )
    val undo = container.undoCoordinator
    HLUndoToastSlot(undo.current, { it.message }, { it.ttl.toInt() }, onUndo = { Task { undo.performUndo() } }, onDismiss = { undo.dismiss() })
}

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String)

/**
 * A server with invented moods, checks and a cycle around Monday, 30 November
 * 2026. The questions of the self-checks are made up here: the real ones come
 * from a server and never stand in this repository.
 */
class WellbeingWorld(mode: Mode = Mode.filled, private val handsOutQuestions: Boolean = true) {
    enum class Mode { filled, empty, broken, silent, cycleOff, refusing }

    @Volatile
    var mode = mode

    /** What the crisis card of a flagged check says; null leaves it to the app. */
    @Volatile
    var crisis: String? = null

    /** The state of the cycle: `IN_CYCLE`, `OVERDUE` or `INSUFFICIENT_DATA`. */
    @Volatile
    var cycleState = "IN_CYCLE"

    /** How many of the last cycles the server knows, the running one included. */
    var knownCycles = 4

    /** The start of a period the server folds into the one that is saved. */
    @Volatile
    var absorbedStart: String? = null

    /** The names of the tags that were made here. */
    private val madeTags = CopyOnWriteArrayList<String>()
    val asked = CopyOnWriteArrayList<Asked>()

    private val never = CountDownLatch(1)
    private val defaults = InMemoryUserDefaults()

    val container: AppContainer = run {
        UserDefaults.standard = defaults
        QuestionnaireWordingCatalog.forget()
        if (handsOutQuestions) defaults.set(listOf(QuestionnaireWordingRepository.capability), forKey = KnownServerVersion.capabilitiesDefaultsKey)
        AppContainer(
            environment = AppEnvironment(baseURL = checkNotNull(url("https://healthlog.test")), bundleID = "dev.healthlog.app", appVersion = "1.7.3", buildNumber = "1"),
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

    init {
        // Without a session the stores ask for nothing.
        runBlocking { container.authStore.bootstrap() }
        container.moduleGate.apply(mapOf("cycle" to true))
    }

    /** Lets the requests of [Mode.silent] go. */
    fun close() {
        never.countDown()
        QuestionnaireWordingCatalog.forget()
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val path = request.url.encodedPath
        asked += Asked(request.method, path + (request.url.encodedQuery?.let { "?$it" } ?: ""), body)
        if (mode == Mode.silent) never.await()
        val (status, answer) = when {
            mode == Mode.refusing && request.method != "GET" -> 422 to """{"data":null,"error":"refused"}"""
            mode == Mode.broken -> 500 to """{"data":null,"error":"down"}"""
            mode == Mode.cycleOff && path.startsWith("/api/cycle") -> 403 to """{"data":null,"error":"off","meta":{"errorCode":"cycle.disabled"}}"""
            else -> data(request, body)?.let { 200 to """{"data":$it,"error":null}""" }
                ?: (404 to """{"data":null,"error":"not found"}""")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }

    private fun data(request: Request, body: String): String? = answerOf(request.method, request.url.encodedPath, request.url, body)

    private fun answerOf(method: String, path: String, url: HttpUrl, body: String): String? = when {
        path == "/api/mental-health/wording" -> wording
        path == "/api/mental-health/assessments" && method == "POST" -> submitted(body)
        path == "/api/mental-health/assessments" -> if (mode == Mode.empty) """{"assessments":[]}""" else checks(url.queryParameter("instrument"))
        path.startsWith("/api/cycle") || path == "/api/auth/me/cycle-prefs" -> cycle(method, path)
        path == "/api/mood/tags" -> tagCatalog(forManagement = url.queryParameter("include") != null)
        path.startsWith("/api/mood") -> mood(method, path, body)
        else -> null
    }

    // MARK: - Mood

    private fun mood(method: String, path: String, body: String): String? = when {
        path == "/api/mood-entries" && method == "GET" -> moods.joinToString(",", """{"entries":[""", """],"meta":{"total":${moods.size},"limit":25,"offset":0}}""")
        path == "/api/mood-entries" -> mood("mood-new", today, score = Regex(""""mood":"(\w+)"""").find(body)?.groupValues?.get(1) ?: "GUT", tags = "", note = null, hour = NOW)
        path == "/api/mood-entries/restore" -> """{"restored":1}"""
        path.startsWith("/api/mood-entries/") -> if (method == "DELETE") """{"deleted":true}""" else mood("mood-new", today, "GUT", """"happy"""", "Spaziergang am See", hour = NOW)
        path == "/api/mood/analytics" -> analytics
        path == "/api/mood/insights" -> if (mode == Mode.empty) """{"tagInfluence":{"flat":[],"structured":[]}}""" else insights
        path == "/api/mood/tags/layout" -> """{"groupOrder":["feelings","sleep","factors","custom"],"placements":{},"updatedAt":"2026-11-20T08:00:00.000Z"}"""
        path == "/api/mood/tags/custom" -> {
            madeTags += checkNotNull(Regex(""""label":"([^"]+)"""").find(body)).groupValues[1]
            madeTag(madeTags.lastIndex)
        }
        path.startsWith("/api/mood/tags") -> tag("custom:garden", "", "Leaf", """"custom":true,"label":"Garten"""")
        else -> null
    }

    private val levels = listOf("LAUSIG", "SCHLECHT", "OKAY", "GUT", "SUPER_GUT")

    /** A mood on most days since the end of August, some days with two. */
    private val moods: List<String>
        get() = if (mode == Mode.empty) emptyList() else (0L until 96L).filter { it % 9 != 4L }.map { ago ->
            val note = if (ago % 5 == 1L) "Früh raus, lange am Wasser gesessen" else null
            val tags = listOf(""""happy"""", """"slept_well"""", """"custom:garden"""", """"slept_poorly"""", "")[(ago % 5).toInt()]
            mood("mood-$ago", today.minusDays(ago), levels[1 + ((ago * 7 + ago / 6) % 4).toInt()], tags, note, hour = "18:${10 + ago % 40}")
        }

    private fun mood(id: String, day: LocalDate, score: String, tags: String, note: String?, hour: String) =
        """{"id":"$id","mood":"$score","tags":[],"tagKeys":[$tags],"moodLoggedAt":"${day}T$hour:00.000Z","source":"MANUAL","note":${note?.let { "\"$it\"" }},
            "ratedFactors":[${if (hour == NOW) "" else """{"key":"factor_stress","rating":2}"""}]}"""

    private val analytics: String
        get() = (0L until 96L).filter { it % 9 != 4L }.reversed().joinToString(",", """{"entries":[""", """],"summary":{"slope7":{"slope":0.04,"direction":"up"},"slope30":{"slope":0.02,"direction":"up"},"avg30LastMonth":3.2,"avg30LastYear":null}}""") { ago ->
            """{"date":"${today.minusDays(ago)}","score":${2 + (ago * 7 + ago / 6) % 4},"samples":1}"""
        }

    private fun influence(tag: String, label: String, category: String, with: Double, without: Double, confidence: String) =
        """{"tag":"$tag","labelKey":"mood.tag.$label","categoryKey":"$category","icon":null,"withDays":14,"withoutDays":31,"withAvg":$with,"withoutAvg":$without,"delta":${with - without},"pValue":0.01,"confidence":"$confidence"}"""

    private fun pattern(id: String, direction: String, values: String) =
        """{"id":"$id","kind":"$id","strength":"moderate","direction":"$direction","values":{"subject":4.1,"comparison":3.3,"delta":0.8$values},"sampleSize":{"subject":12,"comparison":30}}"""

    private val insights = """{"tagInfluence":{"flat":[],"structured":[
            ${influence("happy", "happy", "feelings", 4.3, 3.2, "high")},${influence("slept_well", "sleptWell", "sleep", 4.0, 3.3, "medium")},${influence("slept_poorly", "sleptPoorly", "sleep", 2.6, 3.7, "medium")}]},
        "betterDays":[
            {"source":"tag","key":"slept_well","labelKey":"mood.tag.sleptWell","categoryKey":"sleep","icon":"MoonStar","direction":"up","n":14,"confidence":"high","delta":0.7},
            {"source":"metric","key":"steps","labelKey":null,"categoryKey":null,"icon":null,"direction":"up","n":41,"confidence":"medium","r":0.38}],
        "factorCrosstab":[{"factor":"factor_stress","labelKey":"mood.tag.factorStress","categoryKey":"factors","icon":"Zap","inverse":true,"metricKey":"sleepDuration","display":"hours","mode":"mean",
            "lowDays":12,"highDays":10,"lowAvg":7.4,"highAvg":6.3,"delta":1.1,"pValue":0.02,"qValue":0.03,"confidence":"medium"}],
        "stability":{"score":78,"stdDev":0.6,"band":"steady","days":30},"stabilityWindowDays":365,
        "patterns":[${pattern("weekend", "higher", "")},${pattern("best_weekday", "higher", ""","weekday":5""")},${pattern("delayed_tag", "higher", ""","tagKey":"slept_well","tagLabel":"Gut geschlafen"""")}]}"""

    private fun tag(key: String, labelKey: String, icon: String, more: String = "") =
        """{"key":"$key","labelKey":"$labelKey","icon":"$icon","kind":"BINARY","usageCount":7${if (more.isEmpty()) "" else ",$more"}}"""

    private fun madeTag(index: Int) = tag("custom:made$index", "", "Tag", """"custom":true,"label":"${madeTags[index]}"""")

    private fun factor(key: String, label: String, icon: String, inverse: Boolean) =
        """{"key":"$key","labelKey":"mood.tag.$label","icon":"$icon","kind":"RATED","scaleMin":1,"scaleMax":5,"inverse":$inverse,"usageCount":21}"""

    /** The picker does not get what is hidden or archived. */
    private fun tagCatalog(forManagement: Boolean) = """{"categories":[
        {"key":"feelings","labelKey":"mood.tagCategory.feelings","icon":"Smile","custom":false,"tags":[
            ${tag("happy", "mood.tag.happy", "Smile")},${tag("relaxed", "mood.tag.relaxed", "Leaf")},${tag("tired", "mood.tag.tired", "Moon")}${if (forManagement) "," + tag("sad", "mood.tag.sad", "Frown", """"hidden":true""") else ""}]},
        {"key":"sleep","labelKey":"mood.tagCategory.sleep","icon":"Moon","custom":false,"tags":[
            ${tag("slept_well", "mood.tag.sleptWell", "MoonStar")},${tag("slept_poorly", "mood.tag.sleptPoorly", "Moon")}]},
        {"key":"factors","labelKey":"mood.tagCategory.factors","icon":"SlidersHorizontal","custom":false,"tags":[
            ${factor("factor_sleep_quality", "factorSleepQuality", "MoonStar", inverse = false)},${factor("factor_stress", "factorStress", "Zap", inverse = true)}]},
        {"key":"custom","labelKey":"mood.tagCategory.custom","icon":"Tag","custom":false,"tags":[
            ${tag("custom:garden", "", "Leaf", """"custom":true,"label":"Garten"""")}${madeTags.indices.joinToString("") { "," + madeTag(it) }}${if (forManagement) "," + tag("custom:choir", "", "Music", """"custom":true,"label":"Chor","archived":true""") else ""}]},
        {"key":"hobby","labelKey":null,"icon":"Palette","custom":true,"label":"Hobby","tags":[]}]}"""

    // MARK: - Mental health

    private fun check(id: String, instrument: String, total: Int, band: String, day: String, flagged: Boolean = false) =
        """{"id":"$id","instrument":"$instrument","locale":"de","version":"1","totalScore":$total,"severityBand":"$band","item9Flagged":$flagged,"crisisShownAt":null,
            "takenAt":"${day}T08:00:00.000Z","createdAt":"${day}T08:00:01.000Z","source":"IOS"}"""

    private val history = listOf(
        "PHQ9" to check("phq-3", "PHQ9", 11, "moderate", "2026-11-16", flagged = true),
        "PHQ9" to check("phq-2", "PHQ9", 8, "mild", "2026-10-19"),
        "PHQ9" to check("phq-1", "PHQ9", 13, "moderate", "2026-09-14"),
        "GAD7" to check("gad-1", "GAD7", 5, "mild", "2026-11-29"),
        "WHO5" to check("who-1", "WHO5", 64, "good", "2026-11-30"),
    )

    /** What was sent last, so that the history and the trend know it, as on a server. */
    @Volatile
    private var newest: Triple<String, String, Int>? = null

    private fun checks(instrument: String?): String {
        val sent = newest
        val rows = (listOfNotNull(sent?.let { it.first to it.second }) + history).filter { instrument == null || it.first == instrument }.joinToString(",") { it.second }
        fun point(score: Int, day: String) = """{"score":$score,"takenAt":"${day}T08:00:00.000Z"}"""
        fun trend(n: Int, previous: Pair<Int, String>, latest: Pair<Int, String>): String {
            fun verdict(change: Int) = if (change <= -5) "improved" else if (change >= 5) "worsened" else "within_threshold"
            val sincePrevious = latest.first - previous.first
            val sinceFirst = latest.first - 13
            return """{"instrument":"PHQ9","n":$n,"threshold":5,"first":${point(13, "2026-09-14")},"previous":${point(previous.first, previous.second)},"latest":${point(latest.first, latest.second)},
                "changeFromPrevious":$sincePrevious,"changeFromFirst":$sinceFirst,"sincePrevious":"${verdict(sincePrevious)}","sinceFirst":"${verdict(sinceFirst)}"}"""
        }
        val known = 11 to "2026-11-16"
        val trend = if (sent?.first == "PHQ9") trend(4, previous = known, latest = sent.third to "2026-11-30") else trend(3, previous = 8 to "2026-10-19", latest = known)
        return """{"assessments":[$rows],"trends":[$trend]}"""
    }

    private fun submitted(body: String): String {
        val instrument = Regex(""""instrument":"(\w+)"""").find(body)?.groupValues?.get(1) ?: "PHQ9"
        val items = Regex(""""items":\[([\d,]*)]""").find(body)?.groupValues?.get(1)?.split(',')?.map { it.toInt() }.orEmpty()
        val flagged = instrument == "PHQ9" && items.last() > 0
        val total = items.sum() * if (instrument == "WHO5") 4 else 1
        val band = when (instrument) {
            "WHO5" -> if (total > 50) "good" else "low"
            "SCI" -> if (total > 16) "aboveThreshold" else "belowThreshold"
            else -> if (total >= 10) "moderate" else "mild"
        }
        val check = check("new", instrument, total, band, "2026-11-30", flagged)
        newest = Triple(instrument, check, total)
        return """{"assessment":$check,"actionThreshold":${if (instrument == "WHO5") 50 else 10},"crisis":${crisis.takeIf { flagged }}}"""
    }

    /** Invented sentences of about the length of the real ones. */
    private val wording: String
        get() {
            fun quoted(texts: List<String>) = texts.joinToString(",") { "\"$it\"" }
            fun anchors(values: IntRange, vararg words: String) = values.joinToString(",", "{", "}") { """"$it":"${words[it]}"""" }
            fun instrument(count: Int, validated: Boolean, stems: String, anchors: String, functional: String = "null", attribution: String = """"attribution":"Erfundene Angabe des Servers",""") =
                """{"validated":$validated,"source":"Erfunden",$attribution"stems":$stems,"items":[${quoted(List(count) { "Erfundene Frage Nummer ${it + 1} mit einem Satz, der über zwei Zeilen geht" })}],"anchors":$anchors,"functional":$functional}"""
            val often = anchors(0..3, "Gar nicht", "An einzelnen Tagen", "An vielen Tagen", "An fast allen Tagen")
            val scale = anchors(0..4, "Antwort eins", "Antwort zwei", "Antwort drei", "Antwort vier", "Antwort fünf")
            val period = """{"period":"Erfundener Satz, den jede Frage zu Ende führt:"}"""
            return """{"language":"${language()}","instruments":{
                "PHQ9":${instrument(9, validated = true, period, """{"all":$often}""", """{"title":"Erfundene Zusatzfrage nach dem Alltag","anchors":${anchors(0..3, "Leicht", "Etwas schwer", "Schwer", "Sehr schwer")}}""")},
                "GAD7":${instrument(7, validated = true, period, """{"all":$often}""")},
                "WHO5":${instrument(5, validated = true, period, """{"all":${anchors(0..5, "Nie", "Selten", "Manchmal", "Oft", "Meistens", "Immer")}}""", attribution = "")},
                "SCI":${instrument(8, validated = false, """{"night":"Erfundener Satz über die Nacht:","impact":"Erfundener Satz über den Tag:","finally":"Erfundener Satz zum Schluss:"}""",
                """{"duration":$scale,"nights":$scale,"quality":$scale,"impact":$scale,"problemDuration":$scale}""")}}}"""
        }

    private fun language() = asked.lastOrNull { it.path.startsWith("/api/mental-health/wording") }?.path?.substringAfter("locale=") ?: "de"

    // MARK: - Cycle

    private fun cycle(method: String, path: String): String? = when {
        path == "/api/cycle/calendar" -> calendar
        path == "/api/cycle/cycles" -> cycles
        path == "/api/cycle/profile" || path == "/api/auth/me/cycle-prefs" -> profile
        path == "/api/cycle/insights" -> if (mode == Mode.empty) """{"rows":[],"symptomPatterns":[],"windowDays":180,"cyclesObserved":0}""" else patterns
        path == "/api/cycle/symptoms/custom" && method == "GET" ->
            """{"symptoms":[{"key":"custom:warm","label":"Warme Hände","icon":"Flame","isActive":true,"custom":true}]}"""
        path.startsWith("/api/cycle/symptoms/custom") -> """{"key":"custom:warm","label":"Warme Hände","icon":"Flame","isActive":true,"custom":true}"""
        path == "/api/cycle/period" -> """{"cycle":{"id":"cycle-3","startDate":"2026-11-30"},"absorbed":${absorbedStart?.let { """{"cycleId":"cycle-2","startDate":"$it"}""" }}}"""
        path == "/api/cycle/day-logs/bulk" -> """{"entries":[{"index":0,"status":"updated","id":"day-1"}]}"""
        path == "/api/cycle/day-logs" && method == "GET" -> dayLog
        path.startsWith("/api/cycle/day-logs") -> dayLog
        else -> null
    }

    /** The first days of the last four cycles, the running one last. */
    private val starts = listOf("2026-08-28", "2026-09-25", "2026-10-24", "2026-11-19").map(LocalDate::parse)
    private val nextStart = LocalDate.parse("2026-12-17")

    private val calendar: String
        get() {
            if (mode == Mode.empty) return """{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":0},"verdict":${verdict("INSUFFICIENT_DATA")},"days":[]}"""
            val days = (0L..ChronoUnit.DAYS.between(starts.first(), nextStart.plusDays(20))).joinToString(",") { offset -> day(starts.first().plusDays(offset)) }
            val projection = (1L..4L).joinToString(",") { k ->
                val start = nextStart.plusDays(28 * k)
                """{"k":${k + 1},"start":"$start","bandStart":"${start.minusDays(1 + k)}","bandEnd":"${start.plusDays(1 + k)}"}"""
            }
            return """{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":3},
                "prediction":{"method":"CALENDAR","nextPeriodStart":"$nextStart","nextPeriodStartLow":"2026-12-15","nextPeriodStartHigh":"2026-12-19","fertileWindowStart":"2026-11-28",
                    "fertileWindowEnd":"2026-12-04","predictedOvulation":"2026-12-03","ovulationConfirmed":false,"confidence":0.74,"cyclesObserved":3,"stillLearning":false,"disclaimer":""},
                "verdict":${verdict(cycleState)},"days":[$days],"projection":[$projection],"projectionState":"${if (cycleState == "OVERDUE") "LATE" else "OK"}","meta":{"generatedAt":"2026-11-30T09:40:00.000Z"}}"""
        }

    private fun verdict(state: String): String {
        val spans = """[{"phase":"MENSTRUAL","fraction":0.18},{"phase":"FOLLICULAR","fraction":0.29},{"phase":"OVULATORY","fraction":0.07},{"phase":"LUTEAL","fraction":0.46}]"""
        return when (state) {
            "IN_CYCLE" -> """{"state":"$state","dayOfCycle":12,"cycleLength":28,"phase":"FOLLICULAR","spans":$spans,"cycleStartDate":"2026-11-19","daysUntilNext":17,
                "fertileWindow":{"start":"2026-11-28","end":"2026-12-04","active":true}}"""
            "OVERDUE" -> """{"state":"$state","cycleLength":28,"spans":$spans,"cycleStartDate":"2026-10-24","overdueDays":9,"fertileWindow":{"active":false}}"""
            else -> """{"state":"$state","spans":[],"fertileWindow":{"active":false}}"""
        }
    }

    private fun day(date: LocalDate): String {
        val inCycle = ChronoUnit.DAYS.between((starts + nextStart).last { it <= date }, date).toInt() + 1
        val isPast = date <= today
        val phase = when (inCycle) {
            in 1..5 -> "MENSTRUAL"
            in 6..13 -> "FOLLICULAR"
            in 14..15 -> "OVULATORY"
            else -> "LUTEAL"
        }
        val flow = listOf("MEDIUM", "HEAVY", "MEDIUM", "LIGHT", "SPOTTING").getOrNull(inCycle - 1).takeIf { isPast }
        // A rise after the middle of the cycle, with the small unrest of real readings.
        val temperature = if (isPast && inCycle % 7 != 3) 36.35 + (if (inCycle > 15) 0.32 else 0.0) + (inCycle * 13 % 9) * 0.01 else null
        return """{"date":"$date","phase":"$phase","cycleDay":$inCycle,"isPredictedPeriod":${!isPast && inCycle <= 5},"isFertileWindow":${inCycle in 10..16},"isPredictedOvulation":${inCycle == 15 && !isPast},
            "isPeriodLogged":${flow != null},"isCycleStart":${date in starts},"flow":${flow?.let { "\"$it\"" }},"hasSymptoms":${isPast && inCycle in 1..3},"sexualActivity":${isPast && inCycle == 9},
            "hasNote":${isPast && inCycle == 6},"basalBodyTempC":${temperature?.let { (it * 100).toInt() / 100.0 }}}"""
    }

    private val cycles: String
        get() = if (mode == Mode.empty) """{"cycles":[],"stats":null}""" else starts.indices.reversed().take(knownCycles).joinToString(
            ",", """{"cycles":[""", """],"stats":{"avgLengthDays":28,"lengthVariabilityDays":1.6,"avgPeriodLengthDays":5,"regularity":"REGULAR"}}""",
        ) { index ->
            val next = starts.getOrNull(index + 1)
            val length = next?.let { ChronoUnit.DAYS.between(starts[index], it) }
            """{"id":"cycle-$index","startDate":"${starts[index]}","endDate":${next?.let { "\"${it.minusDays(1)}\"" }},"periodEndDate":"${starts[index].plusDays(4)}","lengthDays":$length}"""
        }

    private val profile = """{"goal":"GENERAL_HEALTH","cycleTrackingEnabled":true,"rawChartMode":false,"predictionEnabled":true,"discreetNotifications":true,"sensitiveCategoryEncryption":false,
        "typicalCycleLength":28,"typicalPeriodLength":null,"lutealPhaseLength":14,"secondarySymptom":"MUCUS"}"""

    private val dayLog = """{"id":"day-1","date":"2026-11-30","cycleId":"cycle-3","flow":"NONE","basalBodyTempC":36.52,"cervicalMucus":"STICKY","sexualActivity":true,"protectedSex":true,
        "symptoms":[{"key":"cramps","severity":2},{"key":"headache"}],"note":"Schlecht geschlafen"}"""

    private val patterns = """{"rows":[
            {"metricKey":"sleepDuration","display":"hours","lutealDays":34,"follicularDays":31,"lutealAvg":6.7,"follicularAvg":7.3,"delta":-0.6,"pValue":0.01,"qValue":0.03,"confidence":"high"},
            {"metricKey":"restingHeartRate","display":"bpm","lutealDays":30,"follicularDays":29,"lutealAvg":63,"follicularAvg":60,"delta":3,"pValue":0.02,"qValue":0.04,"confidence":"medium"}],
        "headline":null,"symptomPatterns":[{"symptomKey":"cramps","counts":{"MENSTRUAL":6,"LUTEAL":2},"total":8,"topPhase":"MENSTRUAL","topShare":0.75}],"windowDays":180,"cyclesObserved":3}"""

    private companion object {
        val today: LocalDate = LocalDate.parse("2026-11-30")
        const val NOW = "09:41"
    }
}
