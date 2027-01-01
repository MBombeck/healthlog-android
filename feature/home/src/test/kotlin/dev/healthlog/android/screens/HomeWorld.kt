package dev.healthlog.android.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.screens.dashboard.DashboardDoors
import dev.healthlog.android.screens.dashboard.DashboardScreen
import dev.healthlog.android.screens.timeline.TimelineGap
import dev.healthlog.android.screens.timeline.TimelinePage
import dev.healthlog.android.screens.timeline.TimelineScreen
import dev.healthlog.android.screens.timeline.TimelineServices
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** The start page as the shell puts it together: on a stack, with the undo at its foot. A page of another module stands there by its name. */
@Composable
fun HomeStack(container: AppContainer) = Box {
    val path = remember { mutableStateListOf<Any>() }
    val doors = remember {
        DashboardDoors(
            openScore = { path += it }, openCycle = { path += "cycle" }, openCheckups = { path += "checkups" }, openMentalWellbeingCheckIn = { path += "check-in" },
            openRhythmEvents = { path += "rhythm events" }, openWeb = { path += it }, openAccount = { path += "account" }, openHealthSync = { path += "health sync" },
            openCustomization = { path += "tiles" }, openCapture = { path += "capture" }, openServerSync = { path += "server" },
        )
    }
    // A tile leaves to another tab, which this stack stands in for.
    val router = container.appRouter
    LaunchedEffect(router) {
        snapshotFlow { router.selectedTab }.collect { tab ->
            if (tab == AppRouter.TabIdentifier.home) return@collect
            path += router.consumePendingInsightsMetric() ?: tab.name
            router.selectedTab = AppRouter.TabIdentifier.home
        }
    }
    NavigationStack(path, root = { DashboardScreen(container, doors) }, destination = { Elsewhere(it, path) })
    val undo = container.undoCoordinator
    HLUndoToastSlot(undo.current, { it.message }, { it.ttl.toInt() }, onUndo = { Task { undo.performUndo() } }, onDismiss = { undo.dismiss() })
}

@Composable
private fun Elsewhere(route: Any, path: MutableList<Any>) = HLNavigationPage(onBack = { path.removeAt(path.lastIndex) }, title = "$route") {}

/** The timeline as the shell puts it together. */
@Composable
fun TimelineStack(container: AppContainer) {
    val path = remember { mutableStateListOf<Any>(TimelinePage) }
    NavigationStack(path, root = {}, destination = { route ->
        if (route == TimelinePage) TimelineScreen(TimelineServices.of(container), openGap = { path += it }, onBack = {}) else Elsewhere(route, path)
    })
}

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String)

/**
 * A server of an invented account around Monday, 30 November 2026, 10:41 in
 * Berlin. The real container talks to it, only the wire is cut.
 *
 * [Mode.asks] is a server of today, [Mode.morning] one that knows the morning
 * but no asks (1.50), [Mode.older] one from before both.
 *
 * @param more answers for further paths, asked first
 * @param isFull more hints than a page shows at once, a hint of the rules, notifications of the watch and a saved order of the tiles, and a life event this autumn
 */
class HomeWorld(mode: Mode = Mode.asks, private val isFull: Boolean = false, private val more: (path: String, query: String) -> String? = { _, _ -> null }) {
    enum class Mode { asks, morning, older, quiet, empty, broken, silent }

    @Volatile
    var mode = mode
    val asked = CopyOnWriteArrayList<Asked>()

    /** What a write is answered with. */
    @Volatile
    var writeStatus = 200

    /** The asks that were put off. */
    private val putOff = CopyOnWriteArrayList<String>()

    @Volatile
    private var isTaken = false

    /** The life events the person entered here. */
    private val lifeEvents = CopyOnWriteArrayList<String>()

    @Volatile
    var layout: String = LAYOUT

    /** The newest pulse of the summary. */
    @Volatile
    var pulse = 64.0

    /** The page of all readings, or null for a server that fails. */
    @Volatile
    var readings: String? = null

    /** The one dose that is taken was taken late. */
    @Volatile
    var lisIsLate = false

    private val never = CountDownLatch(1)

    @Volatile
    private var isCut = false
    private var tellPath: (NetworkPath) -> Unit = {}
    // Not the first start: the tiles are as the person left them.
    private val defaults = InMemoryUserDefaults(mapOf(DashboardLayoutStore.defaultsMigrationKey to true))

    val container: AppContainer = run {
        UserDefaults.standard = defaults
        ServerFeatureKeys.record(
            when (mode) {
                Mode.older -> emptyList()
                Mode.morning -> listOf("daily.morning", "insights.score-origin")
                else -> ServerFeatureKey.entries.map { it.rawValue }
            },
            defaults,
        )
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
            networkPathMonitor = {
                tellPath = it
                it(NetworkPath(true))
            },
            openOutboxStore = { OutboxStore.makeInMemory(ApplicationProvider.getApplicationContext(), PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(ApplicationProvider.getApplicationContext()) },
            webAuthenticationDriver = null,
            httpClient = testClient().addInterceptor(::answer).build(),
        )
    }

    init {
        // Without a session the stores ask for nothing.
        runBlocking { container.authStore.bootstrap() }
        container.moduleGate.apply(mapOf("timeline" to true, "medications" to true, "checkups" to true, "cycle" to true))
    }

    /** The connection goes: the wire is cut and the device knows it. */
    fun goOffline() {
        isCut = true
        tellPath(NetworkPath(false))
    }

    /** Lets the requests of [Mode.silent] go. */
    fun close() = never.countDown()

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val path = request.url.encodedPath
        asked += Asked(request.method, path + (request.url.encodedQuery?.let { "?$it" } ?: ""), body)
        if (mode == Mode.silent) never.await()
        if (isCut) throw UnknownHostException(request.url.host)
        val (status, answer) = when {
            mode == Mode.broken -> 500 to """{"data":null,"error":"down"}"""
            request.method != "GET" -> if (writeStatus == 200) 200 to """{"data":${write(request.method, path, body)},"error":null}""" else writeStatus to """{"data":null,"error":"refused"}"""
            else -> (more(path, request.url.encodedQuery.orEmpty()) ?: read(path))?.let { 200 to """{"data":$it,"error":null}""" } ?: (404 to """{"data":null,"error":"not found"}""")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }

    private fun write(method: String, path: String, body: String): String = when {
        path == "/api/daily/digest/dismiss" -> {
            putOff += Regex(""""itemKey":"([^"]+)"""").find(body)?.groupValues?.get(1).orEmpty()
            """{"ok":true}"""
        }
        // The server answers with what it saved.
        path == "/api/dashboard/widgets" -> body.replaceFirst("{", """{"updatedAt":"2026-11-30T09:41:00.000Z",""")
        path.startsWith("/api/life-events") && method != "DELETE" -> {
            fun field(name: String) = Regex(""""$name":"([^"]*)"""").find(body)?.groupValues?.get(1)
            lifeEvents += """{"id":"new-${lifeEvents.size}","kind":"lifeEvent","start":"${field("startDate")}","end":null,"open":false,"startKnown":true,"label":"${field("title")}"}"""
            """{"id":"new-${lifeEvents.lastIndex}","category":"${field("category")}","startDate":"${field("startDate")}","precision":"${field("precision") ?: "DAY"}","title":"${field("title")}"}"""
        }
        // A reading, answered with what was sent.
        path == "/api/measurements" -> body.replaceFirst("{", """{"id":"new-reading",""")
        path.endsWith("/bulk") -> {
            isTaken = true
            """{"entries":[{"index":0,"status":"inserted","intake":{"id":"t-nap-1","syncVersion":2}}]}"""
        }
        path.startsWith("/api/medications") -> {
            isTaken = method != "DELETE"
            """{"id":"t-nap-1","medicationId":"nap","scheduledFor":"2026-11-30T07:00:00Z","takenAt":"2026-11-30T09:41:00Z","skipped":false}"""
        }
        else -> """{"ok":true}"""
    }

    private fun read(path: String): String? = when (path) {
        "/api/version" -> """{"version":"1.51.0","features":[${ServerFeatureKey.entries.joinToString(",") { "\"${it.rawValue}\"" }}]}"""
        "/api/dashboard/summary" -> if (mode == Mode.empty) summary("null", "") else summary(if (isFull) HIGHLIGHT else "null", metrics)
        "/api/dashboard/widgets" -> layout
        "/api/dashboard/snapshot" -> if (mode == Mode.empty) """{"briefingStale":false,"briefingState":"none","healthScore":null,"scoreRings":[]}""" else if (isFull) SNAPSHOT.replaceFirst("{", """{"tiles":{"order":["bp","weight","sleep"]},"medsToday":{"scheduledTodayAt":["2026-11-30T07:00:00.000Z","2026-11-30T19:00:00.000Z"]},""") else SNAPSHOT
        "/api/measurements" -> readings
        "/api/insights/rhythm-events" -> if (isFull) RHYTHM else null
        "/api/daily/digest" -> digest()
        "/api/daily/morning" -> when (mode) {
            Mode.older -> null
            Mode.empty -> """{"lead":{"rank":8,"key":"in_range","text":"","language":"de"},"cards":[],"generatedAt":"2026-11-30T07:00:00.000Z"}"""
            else -> morning
        }
        "/api/medications" -> if (mode == Mode.empty) "[]" else medications
        "/api/medications/layout" -> """{"version":1,"order":["lis","nap"]}"""
        "/api/medications/intake" -> if (mode == Mode.empty) "[]" else intakes
        "/api/medications/compliance" -> "[]"
        "/api/timeline" -> if (mode == Mode.empty) emptyTimeline else timeline()
        "/api/timeline/readiness" -> """{"lanes":[{"key":"illness","status":"ready","gaps":[]},{"key":"life","status":"empty","gaps":[{"key":"lifeEventsEmpty"}]},{"key":"seizures","status":"empty","gaps":[{"key":"seizuresEmpty"}]}]}"""
        "/api/life-events" -> if (isFull) """{"events":[{"id":"l3","category":"WORK","startDate":"2026-11-10","precision":"DAY","title":"Weniger Stunden"}]}""" else """{"events":[]}"""
        else -> null
    }

    // MARK: - Home

    private fun summary(insight: String, metrics: String) =
        """{"greeting":{"salutation":"Hallo","date":"2026-11-30T09:41:00.000Z"},"compliance":{"scheduledToday":${if (metrics.isEmpty()) 0 else 3},"takenToday":${if (metrics.isEmpty()) 0 else if (isTaken) 2 else 1}},
            "highlightInsight":$insight,"lastUpdated":"2026-11-30T09:30:00.000Z","metrics":[$metrics]}"""

    private fun metric(kind: String, title: String, value: Double, unit: String, trend: String, vararg line: Double, more: String = "") =
        """{"id":"$kind-1","kind":"$kind","title":"$title","latestValue":$value,"unit":"$unit","trend":"$trend","sparkline":[${line.joinToString(",")}],"updatedAt":"2026-11-30T06:30:00.000Z"$more}"""

    private val metrics get() = listOf(
        metric("weight", "Gewicht", 78.4, "kg", "down", 80.1, 79.8, 79.9, 79.2, 78.9, 78.4, more = ""","trendSentiment":"good","direction":"improving","trendWindowDays":30"""),
        metric("bloodPressure", "Blutdruck", 128.0, "mmHg", "flat", 131.0, 127.0, 133.0, 129.0, 126.0, 128.0, more = ""","secondaryValue":82,"trendWindowDays":30"""),
        metric("pulse", "Puls", pulse, "bpm", "flat", 66.0, 65.0, 67.0, 64.0, 63.0, 64.0, more = ""","trendWindowDays":30"""),
        metric("sleep", "Schlaf", 6.1, "h", "down", 7.2, 7.0, 6.8, 7.4, 6.5, 6.1, more = ""","trendSentiment":"bad","trendWindowDays":30"""),
        metric("steps", "Schritte", 4210.0, "", "up", 8120.0, 9420.0, 7010.0, 10230.0, 6900.0, 4210.0, more = ""","trendSentiment":"good","trendWindowDays":30"""),
        metric("mood", "Stimmung", 4.0, "", "up", 3.0, 3.0, 4.0, 3.0, 4.0, 4.0),
        metric("bmi", "BMI", 24.2, "kg/m²", "flat", 24.7, 24.6, 24.4, 24.3, 24.2),
        metric("bodyFat", "Körperfett", 19.4, "%", "flat", 19.9, 19.8, 19.6, 19.5, 19.4),
    ).joinToString(",")

    private fun ask(kind: String, tier: String, key: String, title: String, body: String, first: String, firstIntent: String, href: String?, later: String = "ask.later:ask-later:2026-11-30:$key") =
        if (putOff.any { it.endsWith(key) }) null
        else """{"kind":"$kind","tier":"$tier","itemKey":"$key","title":"$title","body":"$body","subject":null,"actions":[
            {"labelKey":"$first","intent":"$firstIntent"${href?.let { ""","href":"$it"""" }.orEmpty()}},{"labelKey":"daily.action.later","intent":"$later"}],"learnMore":null}"""

    private fun digest(): String {
        if (mode == Mode.empty) return """{"generatedAt":"2026-11-30T07:00:00.000Z","phase":"final","sleepPending":false,"score":null,"line":null,"worthALook":[],"today":[]}"""
        val asks = if (mode != Mode.asks) emptyList() else listOfNotNull(
            if (isTaken) null else ask("dose_window", "safety", "dose_window:nap:2026-11-30T07:00:00.000Z", "Naproxen ist überfällig", "250 mg, geplant für 08:00.", "daily.action.logDose", "dose.log", "/medications/nap", "dose.snooze:nap"),
            ask("sleep_rating", "decision", "sleep_rating:2026-11-30", "Wie hast du geschlafen?", "6 Std. 5 Min. letzte Nacht.", "daily.action.answer", "sleep.rate:2026-11-30", null),
            ask("preventive_care", "due", "preventive_care:waist", "Check-up fällig", "Dein Bauchumfang ist seit zwei Wochen dran.", "daily.action.open", "checkup.view", "/checkups"),
            ask("sync_issue", "due", "sync_issue:withings", "Withings neu verbinden", "Seit gestern kommt nichts mehr an.", "daily.action.reconnectShort", "sync.reconnect", "/settings/integrations#withings"),
        )
        val look = if (mode == Mode.quiet) "" else """{"kind":"preventive_care","itemKey":"preventive_care:mood","title":"Check-up fällig","body":"Stimmung und Sorgen einmal durchgehen","status":"info",
            "actions":[{"labelKey":"daily.action.viewCheckups","intent":"checkup.view","href":"/checkups"}]}"""
        val more = if (!isFull) "" else listOf("sleep" to "Schlafrhythmus ansehen", "bp" to "Blutdruck messen", "labs" to "Laborwerte besprechen").joinToString("") { (key, text) ->
            ""","kind":"preventive_care","itemKey":"preventive_care:$key","title":"Check-up fällig","body":"$text","status":"info","actions":[{"labelKey":"daily.action.viewCheckups","intent":"checkup.view","href":"/checkups"}]}""".replaceFirst(",", ",{")
        }
        return """{"generatedAt":"2026-11-30T07:00:00.000Z","phase":"final","sleepPending":false,"score":{"value":78,"band":"green","delta":1,"numberBand":"green"},
            "topSignal":null,"briefingLead":null,"line":"Ein ruhiger Tag.","worthALook":[$look$more],
            "today":[{"kind":"sleep","label":"Schlaf","value":"6 Std. 5 Min., kürzer als sonst","href":"/insights/sleep"},
                {"kind":"medications","label":"Medikamente","value":"${if (isTaken) 2 else 1} von 3 genommen","href":"/medications","moduleKey":"medications"}]${if (mode == Mode.asks) ""","asks":[${asks.joinToString(",")}]""" else ""}}"""
    }

    private val morning
        get() = """{"lead":{"rank":7,"key":"spo2_low","text":"Heute liegt die Sauerstoffsättigung im Mittel bei 91 %, unter deinem üblichen Bereich.","language":"de"},
            "cards":[{"kind":"night","title":"Letzte Nacht","ring":{"score":64,"band":"yellow","fresh":true,"asOfDay":"2026-11-30"},"lines":[{"text":"Kürzer als sonst: 6 Std. 5 Min., 41 Min. weniger","href":null}],"sourceValues":[],"href":"/insights/scores/sleep"},
                {"kind":"today_different","title":"Heute anders","ring":null,"lines":[{"text":"Tagesmittel Sauerstoffsättigung 91 %, üblich 93 bis 97 %","href":null}],"sourceValues":[],"href":"/insights"}],
            "toDo":{"title":"Heute zu tun"},"generatedAt":"2026-11-30T07:00:00.000Z"${if (mode == Mode.morning) "" else ""","scores":{
                "sleep":{"ring":{"score":64,"band":"yellow","fresh":true,"asOfDay":"2026-11-30"},"line":"6 Std. 5 Min. geschlafen","href":"/insights/scores/sleep","shortLabel":"Schlaf"},
                "readiness":{"ring":{"score":81,"band":"green","fresh":true,"asOfDay":"2026-11-30"},"line":"Gut erholt","href":"/insights/scores/readiness","shortLabel":"Bereit"}},
                "heroRings":{"chosen":["HEALTH_SCORE","SLEEP_SCORE","READINESS"],"shown":["HEALTH_SCORE","SLEEP_SCORE","READINESS"],"choices":["HEALTH_SCORE","SLEEP_SCORE","READINESS","MED_COMPLIANCE","CYCLE"]}"""}}"""

    private fun medication(id: String, name: String, dose: String, times: String) =
        """{"id":"$id","name":"$name","dose":"$dose","active":true,"createdAt":"2026-03-02T08:00:00Z","notificationsEnabled":true,"schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":[$times],"windowStart":"08:00"}]}"""

    private val medications = """[${medication("lis", "Lisinopril", "10 mg", """"08:00"""")},${medication("nap", "Naproxen", "250 mg", """"08:00","20:00"""")}]"""

    private val intakes
        get() = """[{"id":"t-lis","medicationId":"lis","scheduledAt":"2026-11-30T07:00:00Z","status":"taken","takenAt":"2026-11-30T07:05:00Z","state":"taken"${if (lisIsLate) ""","takenLate":true""" else ""}},
            ${if (isTaken) """{"id":"t-nap-1","medicationId":"nap","scheduledAt":"2026-11-30T07:00:00Z","status":"taken","takenAt":"2026-11-30T09:41:00Z","state":"taken"}"""
            else """{"id":"t-nap-1","medicationId":"nap","scheduledAt":"2026-11-30T07:00:00Z","status":"pending","takenAt":null,"state":"overdue","dueAt":"2026-11-30T06:00:00Z","overdueSince":"2026-11-30T08:00:00Z","missedAfter":"2026-11-30T14:00:00Z"}"""},
            {"id":"t-nap-2","medicationId":"nap","scheduledAt":"2026-11-30T19:00:00Z","status":"pending","takenAt":null,"state":"upcoming","dueAt":"2026-11-30T18:00:00Z","overdueSince":"2026-11-30T20:00:00Z","missedAfter":"2026-12-01T01:00:00Z"}]"""

    // MARK: - Timeline

    private fun item(id: String, kind: String, label: String, start: String, end: String? = null, more: String = "") =
        """{"id":"$id","kind":"$kind","label":"$label","start":"$start","end":${end?.let { "\"$it\"" }}$more}"""

    private fun lane(key: String, vararg items: String) = """{"key":"$key","items":[${items.joinToString(",")}]}"""

    private fun points(from: String, step: Long, count: Int, value: (Int) -> Double) = (0 until count).joinToString(",") {
        """{"t":"${LocalDate.parse(from).plusDays(it * step)}","mean":${value(it)},"count":${3 + it % 4}}"""
    }

    private fun timeline() = """{"zoom":"year","bucket":"week","range":{"from":"2025-12-01","to":"2026-11-30","dataFrom":"2024-02-01"},"lanes":[
        ${lane("life", item("l1", "lifeEvent", "Neue Arbeit", "2026-03-01"), item("l2", "travel", "Urlaub am Meer", "2026-07-11", "2026-07-25"), *(if (isFull) arrayOf(item("l3", "lifeEvent", "Weniger Stunden", "2026-11-10")) else emptyArray()), *lifeEvents.toTypedArray())},
        ${lane("illness", item("i1", "chronic", "Bluthochdruck", "2024-02-01", more = ""","open":true"""), item("i2", "episode", "Grippe", "2026-02-03", "2026-02-12"), item("i3", "episode", "Bronchitis", "2026-10-12", "2026-10-30"))},
        ${lane("allergies", item("a1", "allergy", "Birkenpollen", "2024-02-01", more = ""","open":true,"startKnown":false"""))},
        ${lane("medications", item("m1", "medication", "Lisinopril", "2026-01-12", more = ""","open":true,"sub":"5 mg","group":"lis""""), item("m2", "doseChange", "Lisinopril", "2026-05-04", more = ""","sub":"10 mg","group":"lis""""),
            item("m3", "medication", "Naproxen", "2026-02-20", "2026-04-01", more = ""","sub":"250 mg","group":"nap""""))},
        ${lane("vaccinations", item("v1", "vaccination", "Influenza", "2026-10-02"))},
        ${lane("visits", item("b1", "visit", "Hausarztpraxis", "2026-05-04"), item("b2", "visit", "Kardiologie", "2026-09-17"))},
        ${lane("labs", item("d1", "labDay", "", "2026-05-06", more = ""","sub":"12""""), item("d2", "labDay", "", "2026-11-03", more = ""","sub":"9""""))}],
        "series":[{"key":"WEIGHT","unit":"kg","points":[${points("2025-12-01", 7, 52) { 82.5 - it * 0.08 + (it % 5) * 0.2 }}]},
            {"key":"RESTING_HEART_RATE","unit":"bpm","points":[${points("2025-12-01", 7, 52) { 66.0 - (it % 7) + it * 0.02 }}]}],
        "availableSeries":["WEIGHT","RESTING_HEART_RATE","BLOOD_PRESSURE_SYS","MOOD"],
        "labSeries":[],"availableLabs":[{"key":"lab:ldl","biomarkerId":"ldl","name":"LDL","panel":"Lipide","unit":"mg/dL"}],
        "symptomSeries":[],"availableSymptoms":[{"key":"symptom:head","definitionId":"head","label":"Kopfschmerz","isActive":true}]}"""

    private val emptyTimeline = """{"zoom":"year","bucket":"week","range":{"from":"2025-12-01","to":"2026-11-30","dataFrom":null},"lanes":[],"series":[],"availableSeries":[],"labSeries":[],"availableLabs":[],"symptomSeries":[],"availableSymptoms":[]}"""

    private companion object {
        val HIGHLIGHT = """{"id":"hint-1","title":"Dein Blutdruck ist ruhiger geworden","summary":"Der Durchschnitt der letzten sieben Tage liegt unter dem des Monats.","body":"In den letzten sieben Tagen waren es im Mittel 128 zu 82 mmHg, im Monat davor 133 zu 85 mmHg.",
            "severity":"good","recommendations":[],"generatedAt":"2026-11-30T07:00:00.000Z","provider":"rules"}"""
        const val RHYTHM = """{"events":[{"id":"r1","type":"IRREGULAR_RHYTHM_NOTIFICATION","occurredAt":"2026-11-28T03:12:00.000Z"},{"id":"r2","type":"IRREGULAR_RHYTHM_NOTIFICATION","occurredAt":"2026-11-29T04:20:00.000Z"}],"hasEvents":true}"""
        val SNAPSHOT = """{"briefingStale":false,"briefingState":"ready","healthScore":{"band":"green","bandSetter":"ACTIVITY","composition":["BLOOD_PRESSURE","ACTIVITY","SLEEP","WELLBEING"],"confidence":{"band":"high","score":88},"delta":1,"score":78,"scoreVersion":2},
            "scoreRings":[{"id":"READINESS","band":"green","score":81},{"id":"MED_COMPLIANCE","band":"yellow","score":33,"doses":{"scheduled":3,"taken":1}}]}"""
        val LAYOUT = listOf("bp", "weight", "pulse", "sleep", "steps", "mood", "bmi", "bodyFat").withIndex().joinToString(
            ",", """{"version":1,"updatedAt":"2026-11-20T08:00:00.000Z","todayCardVisible":true,"tilesExpanded":true,"selectedScoreRings":["READINESS"],"heroRingOrder":["HEALTH_SCORE","SLEEP_SCORE","READINESS"],"heroRingsVersion":2,"widgets":[""", "]}",
        ) { (order, id) -> """{"id":"$id","order":$order,"visible":true,"tileVisible":true}""" }
    }
}
