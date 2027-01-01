package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** The tab as the shell puts it together: the stack, the pages on it, the undo at the foot. */
@Composable
fun MedicationsTab(container: AppContainer) = Box {
    NavigationStack(
        container.appRouter.medsPath,
        root = { MedicationsScreen(container) },
        destination = { MedicationsDestinations(it, container) },
    )
    val undo = container.undoCoordinator
    HLUndoToastSlot(undo.current, { it.message }, { it.ttl.toInt() }, onUndo = { Task { undo.performUndo() } }, onDismiss = { undo.dismiss() })
}

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String)

/**
 * A server of invented medications around Monday, 30 November 2026, 10:41 in
 * Berlin: one taken, one overdue, one due by injection, one as needed, one kept
 * as a record, one hidden, one archived. The real container talks to it; only
 * the wire is cut.
 */
class MedicationsWorld(
    mode: Mode = Mode.filled,
    /** The dose of every medication, as the web stores it. Null leaves each its own. */
    private val storedDose: String? = null,
) {
    enum class Mode { filled, empty, broken, silent, olderServer, courses, journals, supply }

    @Volatile
    var mode = mode
    val asked = CopyOnWriteArrayList<Asked>()

    /** Requests that have no answer yet. */
    val open = AtomicInteger()

    /** Set: the morning dose of Naproxen was taken at 10:30 from there, and the server answers every write to it with that. */
    @Volatile
    var takenElsewhereVia: String? = null

    /** In [Mode.supply]: the doses of Lisinopril that are left, and the fewest there should be. The server compares them. */
    @Volatile
    var stock = 9

    @Volatile
    var minimum: Int? = 10

    /** The used up tube of the cream was put back. */
    @Volatile
    private var isTubeBack = false

    /** Set: a write is not answered before it opens. */
    @Volatile
    var writeGate: CountDownLatch? = null

    /** Set: today's doses are not answered before it opens. */
    @Volatile
    var todayGate: CountDownLatch? = null

    /** Set: the list of the medications is not answered before it opens. */
    @Volatile
    var medicationsGate: CountDownLatch? = null

    /** Set: today's doses cannot be read. */
    @Volatile
    var todayIsDown = false

    /** Set: what happens to a write in the place of its answer. */
    @Volatile
    var writeFails: (() -> Pair<Int, String>)? = null

    /** What the server calls the open morning dose of Naproxen. Null: it is not in its list any more. */
    @Volatile
    var morningRow: String? = "t-nap-1"

    /** Set: today's list names no dose of Naproxen, and the medication no next one, as on a server that sends none. */
    @Volatile
    var todayLeavesNaproxenOut = false

    /** Set: the rows of Naproxen say nothing of today. An older server is asked for them before a dose is written. */
    @Volatile
    var hasNoRowsOfNaproxen = false

    @Volatile
    private var lisinoprilIsSkippedTomorrow = false

    private val never = CountDownLatch(1)
    private val taken = CopyOnWriteArrayList<String>()
    val defaults = InMemoryUserDefaults()

    val container: AppContainer = run {
        UserDefaults.standard = defaults
        MedicationCapabilities.record(
            setOf(MedicationCapability.doseState, MedicationCapability.currentDoseOpenSlot, MedicationCapability.bulkAlreadyTaken, MedicationCapability.undoPrecondition), defaults,
        )
        AppContainer(
            environment = AppEnvironment(baseURL = checkNotNull(url("https://healthlog.test")), bundleID = "dev.healthlog.app", appVersion = "1.7.0", buildNumber = "1"),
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
    }

    /** Set: the intakes of Naproxen are not answered before it opens. */
    @Volatile
    var intakesGate: CountDownLatch? = null

    /** Set: the history of the doses is not answered before it opens. */
    @Volatile
    var historyGate: CountDownLatch? = null

    /** Set: the history of the doses cannot be read. */
    @Volatile
    var historyIsDown = false

    /** Set: the doses the form of Naproxen reads. */
    @Volatile
    var historyRows: String? = null

    /** Lets the requests of [Mode.silent] go. */
    fun close() = never.countDown()

    private fun answer(chain: Interceptor.Chain): Response {
        open.incrementAndGet()
        return try {
            respond(chain)
        } finally {
            open.decrementAndGet()
        }
    }

    private fun respond(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val path = request.url.encodedPath
        asked += Asked(request.method, path + (request.url.encodedQuery?.let { "?$it" } ?: ""), body)
        if (mode == Mode.silent) never.await()
        if (path.endsWith("/dose-history")) historyGate?.await()
        val isToday = request.method == "GET" && request.url.queryParameter("scope") == "today"
        if (isToday) todayGate?.await()
        if (request.method == "GET" && path == "/api/medications") medicationsGate?.await()
        if (request.method == "GET" && path == "/api/medications/nap/intake") intakesGate?.await()
        val journal = if (mode == Mode.journals && request.method == "GET") MedicationJournals.answer(path) else null
        val (status, answer) = when {
            journal != null -> 200 to """{"data":$journal,"error":null}"""
            mode == Mode.broken || (todayIsDown && isToday) || (historyIsDown && path.endsWith("/dose-history")) -> 500 to """{"data":null,"error":"down"}"""
            request.method != "GET" -> {
                writeGate?.await()
                writeFails?.invoke() ?: write(request.method, path, body)
            }
            path == "/api/medications/nap/dose-history" && mode != Mode.olderServer && request.url.queryParameter("from").orEmpty() >= "2026-11-29" ->
                200 to """{"data":${historyRows ?: napToday},"error":null}"""
            // The rows behind the history, as a delete reads them before it goes out.
            path == "/api/medications/lis/intake" && request.url.queryParameter("limit") == "200" -> 200 to """{"data":$rows,"error":null}"""
            else -> read(path, request.url.queryParameter("scope"))
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }

    private fun write(method: String, path: String, body: String): Pair<Int, String> {
        takenElsewhereVia?.let { via ->
            taken += "nap"
            val slot = body.substringAfter("\"scheduledFor\":\"").substringBefore('"')
            return 200 to """{"data":{"entries":[{"index":0,"status":"alreadyTaken","id":"t-nap-1","takenAt":"$elsewhere","takenVia":"$via","slotInstant":"$slot"}]},"error":null}"""
        }
        if ("\"scheduledFor\":\"2026-12-01T07:00:00Z\"" in body) lisinoprilIsSkippedTomorrow = true
        val isMorning = """"medicationId":"nap","scheduledFor":"2026-11-30T07:00:00Z"""" in body
        if (isMorning) taken += "nap"
        if (method == "DELETE" && path.endsWith("/t-nap-1")) taken -= "nap"
        val id = if (isMorning) "t-nap-1" else "row-1"
        val row = """{"id":"$id","medicationId":"nap","scheduledFor":"2026-11-30T07:00:00Z","takenAt":"2026-11-30T09:41:00Z","skipped":false}"""
        if (mode == Mode.supply && method == "PUT" && path == "/api/medications/lis") {
            minimum = Regex(""""minimumStockDoses":(\d+)""").find(body)?.groupValues?.get(1)?.toInt()
            return 200 to """{"data":$shortOfLisinopril,"error":null}"""
        }
        if (mode == Mode.supply && method == "POST" && path == "/api/medications/lis/inventory") stock += 30
        if (method == "PATCH" && path == "/api/medications/cre/inventory/tube-2" && "\"unitsRemaining\":1" in body) {
            isTubeBack = true
            return 200 to """{"data":{"id":"tube-2","userId":"user-1","medicationId":"cre","state":"ACTIVE","containerType":"OTHER","unitsTotal":null,"unitsRemaining":null},"error":null}"""
        }
        return when {
            path == "/api/medications/layout" -> 200 to """{"data":{"version":1,"order":["nap","lis"],"updatedAt":"2026-11-30T09:42:00Z"},"error":null}"""
            method == "DELETE" -> 200 to """{"data":{"deleted":true},"error":null}"""
            path.endsWith("/bulk") -> 200 to """{"data":{"entries":[{"index":0,"status":"inserted","intake":{"id":"$id","syncVersion":2}}]},"error":null}"""
            else -> 200 to """{"data":$row,"error":null}"""
        }
    }

    private fun read(path: String, scope: String?): Pair<Int, String> {
        val data = when {
            mode == Mode.empty -> if (path == "/api/medications/layout") """{"version":1,"order":[]}""" else "[]"
            path == "/api/medications" && lisinoprilIsSkippedTomorrow -> medications.replace(""""nextDueAt":"2026-12-01T07:00:00Z"""", """"nextDueAt":"2026-12-02T07:00:00Z"""")
            path == "/api/medications" -> when (mode) {
                Mode.courses -> courseStates
                Mode.supply -> "[$shortOfLisinopril,$cream]"
                else -> medications
            }
            path == "/api/medications/layout" -> """{"version":1,"order":["lis","nap","tru","ibu","vit"],"updatedAt":"2026-11-01T08:00:00Z"}"""
            path == "/api/medications/intake" -> if (scope == "today") today else "[]"
            path == "/api/medications/compliance" -> complianceSummary
            path == "/api/medications/ibu/compliance" ->
                """{"applicable":false,"notApplicableReason":"NO_LOCAL_SCHEDULE","compliance7":${window(0, 0, 0)},"compliance30":${window(0, 0, 0)},"dailyCompliance":{}}"""
            path.endsWith("/compliance") -> when {
                "/nap/" in path -> compliance(58, missed = 25, "2026-11-30", "overdue")
                "/tru/" in path -> compliance(100, missed = 0)
                else -> compliance(93, missed = 2)
            }
            path == "/api/medications/nap/intake" && hasNoRowsOfNaproxen -> """{"events":[],"meta":{"total":0,"limit":30,"offset":0}}"""
            path.endsWith("/intake") -> events
            path.endsWith("/dose-history") -> if (mode == Mode.olderServer) return 404 to """{"data":null,"error":"not found"}""" else history
            path == "/api/medications/cre/inventory" -> creamPacks
            path.endsWith("/inventory") -> inventory
            path.endsWith("/courses") -> courses
            path.endsWith("/schedule-revisions") -> earlierPlans
            path == "/api/auth/me/injection-site-prefs" -> """{"globalExcludedInjectionSites":["ARM_RIGHT"]}"""
            path.endsWith("/side-effects") -> """{"items":[],"meta":{"total":0}}"""
            path.endsWith("/phase-config") -> """{"greenValue":60,"greenMode":"MINUTES","yellowValue":30,"yellowMode":"MINUTES","orangeValue":0,"orangeMode":"MINUTES","redValue":240,"redMode":"MINUTES"}"""
            path.endsWith("/efficacy") -> return 404 to """{"data":null,"error":"not found"}"""
            path.endsWith("/glp1") -> """{"doseChanges":[],"recentIntakes":[],"inventory":null}"""
            path == "/api/medications/lis" && mode == Mode.supply -> shortOfLisinopril
            path == "/api/medications/cre" -> cream
            path == "/api/medications/lis" -> lisinopril.dropLast(1) + ""","related":[{"kind":"medication","id":"nap","label":"Naproxen","date":"2026-05-11T00:00:00Z"},{"kind":"encounter","id":"v1","label":"Hausarzt","date":"2026-11-03T09:00:00Z"}]}"""
            path.startsWith("/api/medications/") -> naproxen
            else -> return 404 to """{"data":null,"error":"not found"}"""
        }
        return 200 to """{"data":$data,"error":null}"""
    }

    private val lisinopril = medication(
        "lis", "Lisinopril", "10 mg", """"category":"BLOOD_PRESSURE","lastTakenAt":"2026-11-30T07:05:00Z","nextDueAt":"2026-12-01T07:00:00Z",
        "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00"],"windowStart":"08:00","doseWindows":[{"timeOfDay":"08:00","start":"07:00","end":"09:00"}]}],
        "note":"Mit einem Glas Wasser","courseCount":2,"canEndCourse":true,"canStartCourse":true,"stockDosesRemaining":9,"runwayDays":9,"lowStockTriggerDays":11""",
    )
    private val naproxen get() = if (todayLeavesNaproxenOut) plannedNaproxen.replace(""""nextDueAt":"2026-11-30T07:00:00Z","nextDueOverdue":true,""", "") else plannedNaproxen
    private val plannedNaproxen = medication(
        "nap", "Naproxen", "250 mg", """"category":"PAIN_RELIEF","lastTakenAt":"2026-11-29T19:10:00Z","nextDueAt":"2026-11-30T07:00:00Z","nextDueOverdue":true,
        "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00","20:00"],"windowStart":"08:00"}],"stockDosesRemaining":42,"runwayDays":21""",
    )
    private val shortOfLisinopril
        get() = medication(
            "lis", "Lisinopril", "10 mg", """"schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00"],"windowStart":"08:00"}],
            "stockDosesRemaining":$stock,"runwayDays":${stock * 9},"lowStockTriggerDays":11,"minimumStockDoses":$minimum,"belowMinimumStock":${minimum?.let { stock < it } ?: false}""",
        )

    /** Nobody weighs it: no doses left, no days, and a pack that is there or used up. */
    private val cream = medication(
        "cre", "Zinksalbe", "1 applications", """"asNeeded":true,"deliveryForm":"TOPICAL","schedules":[],"stockDosesRemaining":null,"runwayDays":null,"minimumStockDoses":null,"belowMinimumStock":false""",
    )
    private val creamPacks
        get() = """{"items":[
        {"id":"tube-1","userId":"user-1","medicationId":"cre","state":"IN_USE","containerType":"OTHER","unitsTotal":null,"unitsRemaining":null,"printedExpiry":"2027-06-30T00:00:00Z"},
        {"id":"tube-2","userId":"user-1","medicationId":"cre","state":"${if (isTubeBack) "ACTIVE" else "USED_UP"}","containerType":"OTHER","unitsTotal":null,"unitsRemaining":${if (isTubeBack) "null" else "0"}}
    ],"summary":null,"meta":{"total":2}}"""
    private val medications get() = listOf(
        lisinopril,
        naproxen,
        medication(
            "tru", "Trulicity", "1,5 mg", """"category":"DIABETES","deliveryForm":"INJECTION","treatmentClass":"GLP1","lastTakenAt":"2026-11-23T08:05:00Z","nextDueAt":"2026-11-30T09:00:00Z",
            "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=WEEKLY;BYDAY=MO","timesOfDay":["10:00"],"windowStart":"10:00"}]""",
        ),
        medication("ibu", "Ibuprofen", "400 mg", """"asNeeded":true,"schedules":[]"""),
        medication("vit", "Vitamin D3", "1000 IE", """"category":"VITAMIN","trackIntake":false,"schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["09:00"],"windowStart":"09:00"}]"""),
        medication("hid", "Magnesium", "300 mg", """"category":"SUPPLEMENT","schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["21:00"],"windowStart":"21:00"}]"""),
        medication("old", "Amoxicillin", "500 mg", """"schedules":[],"pausedAt":"2026-09-02T08:00:00Z"""", active = false),
    ).joinToString(",", "[", "]")

    /** Mirrored without a plan, ended with its switch still on, and paused. */
    private val courseStates = listOf(
        medication("mir", "Ramipril", "5 mg", """"category":"BLOOD_PRESSURE","externalSource":"APPLE_HEALTH","schedules":[]"""),
        medication(
            "end", "Doxycyclin", "100 mg", """"startsOn":"2026-11-02","endsOn":"2026-11-09","courseStatus":"ENDED","courseCount":1,
            "schedules":[{"scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","timesOfDay":["08:00"],"windowStart":"08:00"}]""",
        ),
        medication("old", "Amoxicillin", "500 mg", """"schedules":[],"pausedAt":"2026-09-02T08:00:00Z"""", active = false),
    ).joinToString(",", "[", "]")

    private fun medication(id: String, name: String, dose: String, fields: String, active: Boolean = true) =
        """{"id":"$id","name":"$name","dose":"${storedDose ?: dose}","active":$active,"createdAt":"2026-03-02T08:00:00Z","notificationsEnabled":true,$fields}"""

    private val today
        get() = """[
        {"id":"t-lis","medicationId":"lis","scheduledAt":"2026-11-30T07:00:00Z","status":"taken","takenAt":"2026-11-30T07:05:00Z","state":"taken"},
        ${if ("nap" in taken) napTaken + "," else if (morningRow == null) "" else """{"id":"$morningRow","medicationId":"nap","scheduledAt":"2026-11-30T07:00:00Z","status":"pending","takenAt":null,"state":"overdue","dueAt":"2026-11-30T06:00:00Z","overdueSince":"2026-11-30T08:00:00Z","missedAfter":"2026-11-30T14:00:00Z"},"""}
        {"id":"t-nap-2","medicationId":"nap","scheduledAt":"2026-11-30T19:00:00Z","status":"pending","takenAt":null,"state":"upcoming","dueAt":"2026-11-30T18:00:00Z","overdueSince":"2026-11-30T20:00:00Z","missedAfter":"2026-12-01T01:00:00Z"},
        {"id":"t-tru","medicationId":"tru","scheduledAt":"2026-11-30T09:00:00Z","status":"pending","takenAt":null,"state":"due","dueAt":"2026-11-30T08:00:00Z","overdueSince":"2026-11-30T11:00:00Z","missedAfter":"2026-12-02T09:00:00Z"}
        ]""".lines().filterNot { todayLeavesNaproxenOut && "\"nap\"" in it }.joinToString("\n")
    private val elsewhere = "2026-11-30T09:30:00Z"
    private val napTaken
        get() = """{"id":"t-nap-1","medicationId":"nap","scheduledAt":"2026-11-30T07:00:00Z","status":"taken","takenAt":"${if (takenElsewhereVia == null) "2026-11-30T09:41:00Z" else elsewhere}","takenVia":"${takenElsewhereVia ?: "APP"}","state":"taken","takenLate":true}"""

    private fun window(rate: Int, taken: Int, missed: Int) = """{"totalExpected":${taken + missed},"taken":$taken,"skipped":0,"missed":$missed,"rate":$rate,"streak":4}"""
    private fun display(rate: Int, missed: Int, dose: String) =
        """{"shortDays":7,"longDays":30,"short":{"rate":$rate,"taken":7,"expected":7,"missed":0},"long":{"rate":$rate,"taken":28,"expected":30,"missed":$missed},"currentDose":$dose}"""

    private val complianceSummary = """[
        {"medicationId":"lis","applicable":true,"compliance7":${window(100, 7, 0)},"compliance30":${window(93, 28, 2)},"complianceDisplay":${display(93, 2, "null")}},
        {"medicationId":"nap","applicable":true,"compliance7":${window(64, 9, 5)},"compliance30":${window(58, 35, 25)},"complianceDisplay":${display(58, 25, "null")}},
        {"medicationId":"tru","applicable":true,"compliance7":${window(100, 1, 0)},"compliance30":${window(100, 4, 0)},"complianceDisplay":${display(100, 0, "null")}},
        {"medicationId":"ibu","applicable":false,"notApplicableReason":"NO_LOCAL_SCHEDULE","compliance7":${window(0, 0, 0)},"compliance30":${window(0, 0, 0)}},
        {"medicationId":"vit","applicable":false,"notApplicableReason":"INTAKE_NOT_TRACKED","compliance7":${window(0, 0, 0)},"compliance30":${window(0, 0, 0)}}
    ]"""

    private fun compliance(rate: Int, missed: Int, day: String = "2026-12-01", state: String = "upcoming") = buildString {
        val first = Instant.parse("2026-09-02T00:00:00Z")
        val days = (0 until 90).joinToString(",") { index ->
            val day = first.plusSeconds(index * 86_400L).toString().take(10)
            val (onTime, late) = if (index % 23 == 7) 0 to 0 else if (index % 9 == 4) 0 to 1 else 1 to 0
            """"$day":{"expected":1,"taken":${onTime + late},"skipped":0,"onTime":$onTime,"late":$late,"veryLate":0,"due":true,"expectedCount":1}"""
        }
        append("""{"applicable":true,"compliance7":${window(100, 7, 0)},"compliance30":${window(rate, 28, missed)},""")
        append(""""complianceDisplay":${display(rate, missed, """{"targetAt":"${day}T07:00:00Z","state":"$state","dueAt":"${day}T06:00:00Z","overdueSince":"${day}T08:00:00Z","missedAfter":"${day}T14:00:00Z"}""")},""")
        append(""""dailyCompliance":{$days}}""")
    }

    private fun slot(day: String, id: String, status: String, taken: String?, extra: String = "") =
        """{"kind":"slot","at":"${day}T07:00:00Z","timeOfDay":"08:00","status":"$status","intake":{"id":"$id","scheduledFor":"${day}T07:00:00Z","takenAt":${taken?.let { "\"$it\"" }},"skipped":${status == "skipped"},"source":"WEB"}$extra}"""

    /** What the form reads: the day of Naproxen, with nothing taken yet. */
    private val napToday = """{"from":"2026-11-29T17:00:00Z","to":"2026-12-01T04:59:59Z","family":"daily","hasExpectedSlots":true,"rows":[
        {"kind":"slot","at":"2026-11-30T07:00:00Z","timeOfDay":"08:00","status":"missed","state":"overdue","intake":null},
        {"kind":"slot","at":"2026-11-30T19:00:00Z","timeOfDay":"20:00","status":"upcoming","state":"upcoming","intake":null}
    ]}"""

    private val history = """{"from":"2025-11-29T00:00:00Z","to":"2026-11-30T23:59:59Z","family":"daily","hasExpectedSlots":true,"rows":[
        ${slot("2026-11-30", "h1", "taken_on_time", "2026-11-30T07:05:00Z")},
        ${slot("2026-11-29", "h2", "taken_late", "2026-11-29T10:20:00Z")},
        {"kind":"ad_hoc","at":"2026-11-28T16:00:00Z","status":"ad_hoc","nearestSlot":{"at":"2026-11-28T07:00:00Z","timeOfDay":"08:00","filled":false},"intake":{"id":"h3","scheduledFor":"2026-11-28T16:00:00Z","takenAt":"2026-11-28T16:00:00Z","skipped":false,"doseTaken":"5 mg","source":"REMINDER"}},
        {"kind":"slot","at":"2026-11-28T07:00:00Z","timeOfDay":"08:00","status":"missed","intake":null},
        ${slot("2026-11-27", "h4", "skipped", null)},
        ${slot("2026-11-26", "h5", "taken_on_time", "2026-11-26T07:01:00Z", ""","pinned":true""")},
        ${slot("2026-11-25", "h6", "taken_on_time", "2026-11-25T07:01:00Z")}
    ]}"""

    private val rows = """{"events":[
        {"id":"h1","scheduledFor":"2026-11-30T07:00:00Z","takenAt":"2026-11-30T07:05:00Z","skipped":false,"syncVersion":1},
        {"id":"h2","scheduledFor":"2026-11-29T07:00:00Z","takenAt":"2026-11-29T10:20:00Z","skipped":false,"syncVersion":3}
    ],"meta":{"total":2,"limit":200,"offset":0}}"""

    private val events = (0 until 9).joinToString(",", """{"events":[""", """],"meta":{"total":41,"limit":30,"offset":0}}""") { index ->
        val day = Instant.parse("2026-11-30T07:00:00Z").minusSeconds(index * 86_400L)
        val isTaken = index % 4 != 2
        """{"id":"e$index","scheduledFor":"$day","takenAt":${if (isTaken) "\"${day.plusSeconds(300)}\"" else "null"},"skipped":${index == 2},"injectionSite":null}"""
    }

    private val inventory = """{"items":[
        {"id":"box-1","userId":"user-1","medicationId":"lis","state":"IN_USE","containerType":"BLISTER","unitsTotal":30,"unitsRemaining":9,"printedExpiry":"2027-06-30T00:00:00Z"},
        {"id":"box-2","userId":"user-1","medicationId":"lis","state":"EXPIRED","containerType":"BLISTER","unitsTotal":30,"unitsRemaining":4,"printedExpiry":"2026-10-31T00:00:00Z"}
    ],"summary":{"unitsRemaining":9,"unitsTotal":30,"dosesRemaining":9,"dosesTotal":30,"expiredUnits":4},"meta":{"total":2}}"""

    private val earlierPlans = """{"revisions":[
        {"id":"p2","validFrom":"2026-03-02T00:00:00Z","validUntil":"2026-09-14T00:00:00Z","entries":[{"timesOfDay":["08:00","20:00"],"dose":"5 mg","scheduleType":"SCHEDULED","rrule":"FREQ=DAILY","rollingIntervalDays":null,"daysOfWeek":null,"cyclicOnWeeks":null,"cyclicOffWeeks":null,"rhythmUnreadable":false}]},
        {"id":"p1","validFrom":"2025-01-10T00:00:00Z","validUntil":"2025-12-20T00:00:00Z","entries":[]}
    ]}"""

    private val courses = """{"canStartCourse":true,"courses":[
        {"id":"c2","startsOn":"2026-03-02","endsOn":null,"status":"CURRENT"},
        {"id":"c1","startsOn":"2025-01-10","endsOn":"2025-12-20","endedAt":"2025-12-20T17:30:00Z","status":"ENDED"}
    ]}"""
}
