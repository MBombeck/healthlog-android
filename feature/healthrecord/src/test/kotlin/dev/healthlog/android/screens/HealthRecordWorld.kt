package dev.healthlog.android.screens

import android.app.Application
import android.telephony.TelephonyManager
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLUndoToastSlot
import dev.healthlog.android.designsystem.LocalVisitSlots
import dev.healthlog.android.designsystem.NavigationStack
import dev.healthlog.android.designsystem.TabPages
import dev.healthlog.android.designsystem.VisitSlots
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.robolectric.Shadows.shadowOf

/** The row of the address book stands in another module, so this one only shows what it gets. */
private val visitSlots = VisitSlots(practitionerRow = { title, _, current, _, _ -> HLRow(title, value = current?.name) }, visitSheet = {})
/** The page behind [route] on the stack of the More tab, with the undo at the foot, as the shell puts it together. */
@Composable
fun HealthRecordStack(world: HealthRecordWorld, route: Any) = Box {
    val container = world.container
    val path = container.appRouter.morePath
    CompositionLocalProvider(LocalVisitSlots provides visitSlots) {
        NavigationStack(
            path,
            root = { HealthRecordDestinations(route, container, world.routes, onBack = { path.pop() }) },
            // The shell has the pages of the other areas.
            destination = { if (isHealthRecordRoute(it)) HealthRecordDestinations(it, container, world.routes, onBack = { path.pop() }) },
        )
    }
    val undo = container.undoCoordinator
    HLUndoToastSlot(undo.current, { it.message }, { it.ttl.toInt() }, onUndo = { Task { undo.performUndo() } }, onDismiss = { undo.dismiss() })
}

/** [HealthRecordStack] as one of two tabs, the way the shell shows it. The other tab is empty. */
@Composable
fun HealthRecordTab(world: HealthRecordWorld, route: Any, isInFront: Boolean) = TabPages(listOf(true, false), isInFront) { if (it) HealthRecordStack(world, route) }

/** One request the app sent. */
data class Asked(val method: String, val path: String, val body: String, val key: String?) {
    override fun toString(): String = "$method $path"
}

/** A server with an invented health record around Monday, 30 November 2026, 10:41 in Berlin. The real container talks to it; only the wire is cut. */
class HealthRecordWorld(
    mode: Mode = Mode.filled,
    serverVersion: String = "1.51.0",
    /** The country of the network the phone is in. */
    network: String = Locale.getDefault().country,
) {
    enum class Mode { filled, empty, broken, silent, off }

    @Volatile
    var mode = mode

    /** Answers that come before the usual ones, by "METHOD /path". */
    val overrides = ConcurrentHashMap<String, Pair<Int, String>>()

    /** Asked before everything else. Null leaves the answer to the world. */
    @Volatile
    var handler: ((method: String, path: String, body: String) -> Pair<Int, String>?)? = null
    val asked = CopyOnWriteArrayList<Asked>()

    /** What was opened outside of the record. */
    val opened = mutableListOf<String>()

    private val never = CountDownLatch(1)
    private val defaults = InMemoryUserDefaults()

    val container: AppContainer = run {
        UserDefaults.standard = defaults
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

    val routes = HealthRecordRoutes(
        editProfile = HealthRecordDoor(leavesApp = true) { opened += "profile" },
        injectionSites = HealthRecordDoor(leavesApp = false) { opened += "injectionSites" },
        labResult = { reading, _, _ -> SideEffect { opened += "lab ${reading.id}" } },
        document = { document, _, _ -> SideEffect { opened += "document ${document.id}" } },
        visit = { id, _, _ -> SideEffect { opened += "visit $id" } },
        episodeDocuments = {},
    )

    /** Lets the requests of [Mode.silent] go. */
    fun close() {
        never.countDown()
        ServerFeatureMirror.shared.store(null)
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
        val path = request.url.encodedPath
        asked += Asked(request.method, path + (request.url.encodedQuery?.let { "?$it" } ?: ""), body, request.header("Idempotency-Key"))
        if (mode == Mode.silent && path != ME) never.await()
        val (status, answer) = overrides["${request.method} $path"] ?: handler?.invoke(request.method, path, body) ?: when {
            path == ME -> 200 to """{"data":$account,"error":null}"""
            mode == Mode.broken -> 500 to """{"data":null,"error":"down"}"""
            mode == Mode.off -> 403 to """{"data":null,"error":"off","meta":{"errorCode":"module.disabled","module":"${module(path)}"}}"""
            else -> data(request.method, path)?.let { 200 to """{"data":$it,"error":null}""" } ?: (404 to """{"data":null,"error":"not found"}""")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("answer")
            .body(answer.toResponseBody("application/json".toMediaType())).build()
    }

    private fun module(path: String): String = when {
        path.startsWith("/api/illness") || path.startsWith("/api/symptoms") -> "illness"
        path.startsWith("/api/seizures") -> "seizures"
        path.startsWith("/api/environment") -> "environment"
        path.startsWith("/api/vaccinations") -> "vaccinations"
        else -> "profile"
    }

    private fun data(method: String, path: String): String? = if (method == "GET") {
        if (mode == Mode.empty) nothing[path] else read(path)
    } else {
        written(method, path)
    }

    private val nothing = mapOf(
        "/api/allergies" to "[]",
        "/api/family-history" to "[]",
        "/api/auth/me/diabetes" to """{"hasDiabetes":false}""",
        "/api/illness/episodes" to "[]",
        "/api/illness/insights" to """{"windowDays":365,"episodeCount":0,"resolvedCount":0,"typicalRecoveryGapDays":null,"gapSampleSize":0,"byMonth":{},"byType":{}}""",
        "/api/symptoms/events" to """{"events":[],"hasMore":false}""",
        "/api/symptoms/definitions" to """{"definitions":[],"limit":30}""",
        "/api/vaccinations" to """{"vaccinations":[],"renewals":[]}""",
        "/api/anamnesis/emergency" to "{}",
        "/api/vaccinations/custom" to "[]",
        "/api/practitioners" to "[]",
        "/api/seizures" to """{"types":[],"settings":{"rule":{"count":2,"windowHours":24},"niceRule":{"count":3,"windowHours":24}},"events":[],"summary":null,"truncated":false}""",
        "/api/anamnesis/life-circumstances" to LifeCircumstancesFixtures.payload(
            LifeCircumstancesFixtures.unanswered, derived = """{"packYears":null,"activityMinutesPerWeek":null,"freeWeekdays":null,"screeningHints":[]}""",
            auditC = """{"latest":null,"history":[],"offerDue":true,"instrument":$instrument}""",
        ),
        "/api/anamnesis/facts" to """{"current":{},"history":[]}""",
        "/api/coach/about-me" to """{"updatedAt":null}""",
        "/api/environment" to """{"home":null,"travel":[],"context":{"days":0,"latestDate":null,"latestFetchedAt":null},"attribution":"Weather data by Open-Meteo.com"}""",
        "/api/dawarich/status" to """{"connected":false}""",
        "/api/user/profile" to """{"username":"person","email":"person@example.org"}""",
        "/api/medications" to "[]",
    )

    private fun read(path: String): String? = when (path) {
        "/api/allergies" -> allergies
        "/api/family-history" -> family
        "/api/auth/me/diabetes" -> """{"hasDiabetes":true}"""
        "/api/illness/episodes" -> episodes
        "/api/illness/episodes/cold" -> cold
        "/api/illness/episodes/cold/correlation" -> correlation
        "/api/illness/insights" ->
            """{"windowDays":365,"episodeCount":7,"resolvedCount":5,"typicalRecoveryGapDays":2.5,"gapSampleSize":4,"gapDriverType":"RESTING_HEART_RATE","byMonth":{"2026-02":1,"2026-06":2,"2026-10":1,"2026-11":3},"byType":{"INFECTION":4,"INJURY":1,"CHRONIC":2}}"""
        "/api/symptoms/events" -> """{"events":[$headache,$coughing],"hasMore":false}"""
        "/api/symptoms/definitions" -> definitions
        "/api/vaccinations" -> vaccinations
        "/api/vaccinations/dose-1" -> tetanus.dropLast(1) + ""","documents":[{"id":"doc-1","label":"Impfpass Seite 3","date":"2026-09-14","mimeType":"image/jpeg"}]}"""
        "/api/vaccinations/dose-2" -> travel
        "/api/vaccinations/dose-3" -> influenza
        "/api/settings/module-list-layout" -> """{"version":1,"lists":{"labs":{"groupBy":"category"},"vaccinations":{"groupBy":"category"}}}"""
        "/api/anamnesis/emergency" ->
            """{"bloodType":"A_POS","organDonor":"YES","advanceDirective":null,"contacts":"Alex, 0151 000000","contactsUnreadable":false,"implants":null,"implantsUnreadable":false,"note":null,"noteUnreadable":true}"""
        "/api/vaccinations/custom" -> """[{"id":"own-1","name":"Reiseimpfung","components":["typhoid","cholera"],"typicalSeriesDoses":2,"boosterIntervalMonths":36}]"""
        "/api/practitioners" -> """[{"id":"p1","name":"Dr. Beispiel","specialty":"GENERAL","practice":"Praxis am Markt"}]"""
        "/api/seizures" -> diary
        "/api/seizures/types" -> """{"types":[$seizureType]}"""
        "/api/seizures/events/seizure-1" -> seizureEvent
        "/api/anamnesis/life-circumstances" -> LifeCircumstancesFixtures.full(auditC = """{"latest":$audit,"history":[$audit,{"id":"audit-0","takenAt":"2025-11-02T09:00:00.000Z","totalScore":3}],"offerDue":false,"instrument":$instrument}""")
        "/api/anamnesis/facts" -> facts
        "/api/coach/about-me" -> """{"updatedAt":"2026-11-01T08:00:00.000Z"}"""
        "/api/environment" -> environment
        "/api/dawarich/status" -> """{"connected":true,"oldestDay":"2026-01-01","latestDay":"2026-11-30"}"""
        "/api/user/profile" -> profile
        "/api/medications" ->
            """[{"id":"med-2","name":"Trulicity","dose":"1,5 mg","active":true,"createdAt":"2026-03-02T08:00:00Z","notificationsEnabled":true,"deliveryForm":"INJECTION","schedules":[]}]"""
        else -> when {
            path.startsWith("/api/illness/episodes/") && path.endsWith("/day-logs") -> """{"dayLogs":[$feverDay,$quietDay],"meta":{"total":2,"limit":200,"offset":0}}"""
            path.startsWith("/api/day/") -> day
            else -> null
        }
    }

    private fun written(method: String, path: String): String = when {
        method == "DELETE" -> """{"deleted":true}"""
        path.startsWith("/api/allergies") -> allergy("allergy-1", "Penicillin", "MEDICATION", "\"SEVERE\"", "ACTIVE")
        path.startsWith("/api/family-history") -> relative("family-1", "MOTHER", "Bluthochdruck", 52)
        path.endsWith("/day-logs") -> feverDay
        path.startsWith("/api/illness") -> cold
        path.startsWith("/api/symptoms/events") -> headache
        path.startsWith("/api/vaccinations") -> tetanus
        path.startsWith("/api/seizures/types") -> seizureType
        path.startsWith("/api/seizures/settings") -> """{"rule":{"count":3,"windowHours":12},"niceRule":{"count":3,"windowHours":24}}"""
        path.contains("/rescue") -> rescueDose
        path.startsWith("/api/seizures") -> seizureEvent
        path.startsWith("/api/anamnesis/audit-c") -> """{"result":$audit}"""
        path.startsWith("/api/anamnesis/facts") -> revision("fact-1", "SMOKING_STATUS", "NEVER")
        path.endsWith("/ai-sections") -> """{"updatedAt":"2026-11-30T09:41:00.000Z"}"""
        path.endsWith("/diabetes") -> """{"hasDiabetes":true}"""
        else -> "{}"
    }

    // The record.

    private val stamps = """"createdAt":"2026-11-01T08:00:00.000Z","updatedAt":"2026-11-01T08:00:00.000Z""""

    private fun allergy(id: String, substance: String, category: String, severity: String, status: String) =
        """{"id":"$id","substance":"$substance","category":"$category","type":"ALLERGY","severity":$severity,"status":"$status","onsetAt":"2019-05-04T12:00:00Z","reaction":"Ausschlag","note":null,$stamps}"""

    private val allergies = listOf(
        allergy("allergy-1", "Penicillin", "MEDICATION", "\"SEVERE\"", "ACTIVE"),
        allergy("allergy-2", "Birkenpollen", "ENVIRONMENT", "\"MILD\"", "ACTIVE"),
        allergy("allergy-3", "Kuhmilch", "FOOD", "null", "RESOLVED"),
    ).joinToString(",", "[", "]")

    private fun relative(id: String, relationship: String, condition: String, age: Int?) =
        """{"id":"$id","relationship":"$relationship","condition":"$condition","ageAtOnset":$age,"note":null,$stamps}"""

    private val family = listOf(
        relative("family-1", "MOTHER", "Bluthochdruck", 52),
        relative("family-2", "GRANDFATHER_PATERNAL", "Diabetes Typ 2", null),
    ).joinToString(",", "[", "]")

    private fun episode(id: String, label: String, type: String, lifecycle: String, onset: String, resolved: String?, parent: String? = null, extra: String = "") =
        """{"id":"$id","label":"$label","type":"$type","lifecycle":"$lifecycle","onsetAt":"${onset}T08:00:00.000Z","resolvedAt":${resolved?.let { "\"${it}T08:00:00.000Z\"" }},"parentConditionId":${parent?.let { "\"$it\"" }},"note":${if (id == "cold") "\"Seit dem Wochenende\"" else "null"},$stamps$extra}"""

    private val cold = episode(
        "cold", "Erkältung", "INFECTION", "ACUTE", "2026-11-26", null,
        extra = ""","related":[{"kind":"medication","id":"med-1","label":"Naproxen","date":"2026-11-26T00:00:00.000Z"},{"kind":"encounter","id":"visit-1","label":"Hausarzt","date":"2026-11-27T00:00:00.000Z"}]""",
    )
    private val episodes = listOf(
        cold,
        episode("asthma", "Asthma", "CHRONIC", "CHRONIC_ONGOING", "2014-03-01", null),
        episode("flare", "Schub im Herbst", "CHRONIC", "FLARE", "2026-10-02", null, parent = "asthma"),
        episode("ankle", "Knöchel verstaucht", "INJURY", "ACUTE", "2026-06-01", "2026-06-20"),
    ).joinToString(",", "[", "]")

    private val feverDay =
        """{"id":"log-1","episodeId":"cold","date":"2026-11-29","functionalImpact":2,"feverC":38.4,"symptoms":[{"key":"cough","severity":2},{"key":"fatigue","severity":3}],"note":"Schlecht geschlafen","updatedAt":"2026-11-29T20:00:00.000Z"}"""
    private val quietDay =
        """{"id":"log-2","episodeId":"cold","date":"2026-11-28","functionalImpact":1,"feverC":null,"symptoms":[],"note":null,"updatedAt":"2026-11-28T20:00:00.000Z"}"""

    private val correlation = """{"episodeId":"cold","status":"ok","value":{"episodeId":"cold","recoveryGapDays":2,"gapDriverType":"RESTING_HEART_RATE","feltBetterDay":"2026-11-28",
        "preOnset":[{"type":"HEART_RATE_VARIABILITY","day":"2026-11-25","value":31,"baselineCenter":48,"deviationSd":-1.6,"direction":"below","adverse":true}],
        "nadir":[{"type":"RESTING_HEART_RATE","day":"2026-11-27","value":71,"baselineCenter":58,"deviationSd":2.4,"direction":"above","adverse":true}],
        "returns":[{"type":"RESTING_HEART_RATE","returnedDay":"2026-11-30","gapDays":2}],
        "redFlags":[{"type":"BODY_TEMPERATURE","reason":"sustained_fever","worstValue":39.2,"days":4}],
        "sleepContext":{"baselineMeanMinutes":440,"episodeMeanMinutes":398,"deltaMinutes":-42,"nightsCounted":4}},
        "coverage":{"requiredInputs":3,"presentInputs":3,"historyDays":90,"missing":[]},"confidence":{"score":0.8,"band":"high"},
        "provenance":{"inputs":["RESTING_HEART_RATE"],"source":"server","windowDays":90,"computedAt":"2026-11-30T03:00:00.000Z"},"reason":null}"""

    private val headache =
        """{"id":"event-1","definitionId":"headache","occurredAt":"2026-11-29T10:00:00.000Z","intensity":6,"note":"Nach dem Essen","episodeId":"cold","doseOffset":{"intakeId":"intake-1","title":"Naproxen 250 mg","minutes":90}}"""
    private val coughing =
        """{"id":"event-2","definitionId":"coughing","occurredAt":"2026-11-28T21:30:00.000Z","intensity":3,"note":null,"episodeId":"cold"}"""
    private val definitions = """{"definitions":[
        {"id":"headache","label":"Kopfschmerz","sortOrder":0,"isActive":true,"recent":{"count30d":5,"lastOccurredAt":"2026-11-29T10:00:00.000Z"}},
        {"id":"coughing","label":"Husten","sortOrder":1,"isActive":true,"recent":{"count30d":2,"lastOccurredAt":"2026-11-28T21:30:00.000Z"}},
        {"id":"nausea","label":"Übelkeit","sortOrder":2,"isActive":true},
        {"id":"tired","label":"Müdigkeit","sortOrder":3,"isActive":true},
        {"id":"aura","label":"Aura","icon":"Zap","sortOrder":5,"isActive":true},
        {"id":"old","label":"Nicht mehr","sortOrder":4,"isActive":false}],"limit":30}"""

    private val tetanus =
        """{"id":"dose-1","occurredAt":"2026-09-14","antigenSlug":"tetanus","vaccineName":"Boostrix","doseNumber":2,"seriesDoses":3,"lotNumber":"AC52B123","site":"LEFT_ARM","catalogEntry":{"slug":"tetanus"},"series":[{"antigen":"tetanus","position":2,"total":3,"booster":false}],"practitioner":{"id":"p1","name":"Dr. Beispiel","practice":"Praxis am Markt"},"note":"Arm war zwei Tage schwer","lotExpiresOn":"2027-03-31"}"""
    private val travel = """{"id":"dose-2","occurredAt":"2026-01-20","customVaccine":{"id":"own-1","name":"Reiseimpfung"},"customVaccineId":"own-1","series":[],"lotExpiresOn":null}"""
    private val influenza =
        """{"id":"dose-3","occurredAt":"2025-10-02","antigenSlug":"influenza","vaccineName":null,"site":"RIGHT_ARM","series":[{"antigen":"influenza","position":1,"total":null,"booster":true}],"lotExpiresOn":null}"""
    private val vaccinations = """{"vaccinations":[$tetanus,
        $travel,
        $influenza],"renewals":[{"antigen":"tetanus","dueAt":"2036-09-14T07:00:00.000Z"}]}"""

    private val seizureType =
        """{"id":"type-1","label":"Starren","ilaeType":"FOCAL_IMPAIRED","usualDurationSec":90,"rescuePlan":"Nach fünf Minuten Midazolam in die Wangentasche.","rescueMedicationId":"med-9","rescueMedicationName":"Midazolam","rescueDoseAmount":7.5,"rescueDoseUnit":"mg","rescueRoute":"BUCCAL","sortOrder":0,"archived":false,"alert":{"seconds":300,"source":"t1"}}"""
    private val rescueDose =
        """{"id":"rescue-1","eventId":"seizure-1","medicationId":"med-9","medicationName":"Midazolam","doseAmount":7.5,"doseUnit":"mg","route":"BUCCAL","givenAt":"2026-11-29T10:05:00.000Z","givenBy":"PARENT","effect":"STOPPED","seizureEndedAt":null,"intakeEventId":"intake-1"}"""
    private val seizureEvent =
        """{"id":"seizure-1","typeProfileId":"type-1","ilaeType":null,"effectiveIlaeType":"FOCAL_IMPAIRED","onsetAt":"2026-11-29T10:00:00.000Z","onsetPrecision":"EXACT","durationSec":367,"durationSource":"TIMED","count":1,"certainty":"CONFIRMED","sleepState":"AWAKE","semiology":["STARING"],"triggers":["FEVER"],"postictal":["SLEEP"],"injuries":[],"incontinence":null,"emergency":"NONE","witnessed":true,"witnessRole":"PARENT","loggedBy":"owner","loggedByViewer":true,"loggedByName":null,"note":"Am Tisch","rescueDoses":[$rescueDose],"flags":{"overT1":true,"prolonged":null},$stamps}"""
    private val diary = """{"types":[$seizureType],"settings":{"rule":{"count":2,"windowHours":24},"niceRule":{"count":3,"windowHours":24}},"events":[$seizureEvent,
        {"id":"seizure-2","typeProfileId":null,"effectiveIlaeType":"UNKNOWN_UNDETERMINED","onsetAt":"2026-11-12T23:00:00.000Z","onsetPrecision":"UNKNOWN_TIME","durationSec":null,"durationSource":"UNKNOWN","count":3,"certainty":"SUSPECTED","sleepState":"ASLEEP","semiology":[],"triggers":[],"postictal":[],"injuries":[],"emergency":"NONE","loggedBy":"owner","loggedByViewer":true,"rescueDoses":[],"flags":{},$stamps}],
        "summary":{"from":"2026-09-01T00:00:00.000Z","days":90,"seizures":4,"suspected":1,"seizureDays":2,"streak":{"daysSinceLast":1,"lastAt":"2026-11-29T10:00:00.000Z","longestFreeDays":31},"clusters":[{"startAt":"2026-11-12T20:00:00.000Z","endAt":"2026-11-12T23:00:00.000Z","seizureCount":3,"eventIds":["seizure-2"]}],"niceClusterCount":1},"truncated":false}"""

    private val audit =
        """{"id":"audit-1","takenAt":"2026-11-02T09:00:00.000Z","totalScore":5,"locale":"de","cutoff":{"value":4,"sex":"female","source":"S3_ALCOHOL_DE","sourceLabel":"S3-Leitlinie","sourceUrl":"https://example.org/audit"},"aboveCutoff":true,"validatedLocale":true}"""

    private fun revision(id: String, kind: String, value: String, until: String? = null) =
        """{"id":"$id","kind":"$kind","value":"$value","unreadable":false,"validFrom":"2026-01-01T00:00:00.000Z","validUntil":${until?.let { "\"$it\"" }},"provenance":"USER_REPORTED","supersededByRevisionId":null,"createdAt":"2026-01-01T08:00:00.000Z"}"""

    private val facts = """{"current":{"SMOKING_STATUS":${revision("fact-1", "SMOKING_STATUS", "FORMER")}},
        "history":[${revision("fact-1", "SMOKING_STATUS", "FORMER")},${revision("fact-0", "SMOKING_STATUS", "CURRENT", until = "2026-01-01T00:00:00.000Z")}]}"""

    private val environment = """{"home":{"lat":51.48,"lon":7.22,"label":"Springfield","timezone":"Europe/Berlin","since":"2026-01-01T00:00:00.000Z"},
        "travel":[{"id":"trip-1","startDate":"2026-07-01","endDate":"2026-07-14","lat":1,"lon":2,"label":"Am Meer"}],
        "context":{"days":180,"latestDate":"2026-11-29","latestFetchedAt":"2026-11-30T03:00:00.000Z"},"attribution":"Weather data by Open-Meteo.com",
        "lastFetchFailure":{"lastFailedAt":"2026-11-30T03:00:00.000Z","failures":2}}"""
    private val day = """{"movement":{"distance":{"unit":"km","total":42.5,"driving":30,"train":null},"placesVisited":3,"awayFromHomeMinutes":200,"travel":{"isTravelDay":true,"countryCode":"NL"}},
        "weather":{"temperature":{"unit":"celsius","min":3.4,"max":9.1},"precipitation":{"unit":"mm","total":2.5},"pressureSwingHpa":11,"flags":{"hotNight":false,"veryPoorAir":false,"highPollen":["birch"]}}}"""

    private val profile =
        """{"username":"person","displayName":"Eine Person","email":"person@example.org","heightCm":176,"dateOfBirth":"1985-04-12","gender":"FEMALE","timezone":"Europe/Berlin","locale":"de","insurerName":"Musterkasse"}"""

    init {
        KnownServerVersion.record(ServerVersionInfo(serverVersion), defaults)
        shadowOf(ApplicationProvider.getApplicationContext<Application>().getSystemService(TelephonyManager::class.java)).setNetworkCountryIso(network.lowercase())
        runBlocking {
            // Without a session the stores ask for nothing.
            container.authStore.bootstrap()
            container.moduleGate.load()
        }
    }

    private companion object {
        const val ME = "/api/auth/me"

        /** Whatever else the server does, it says what the account may see. */
        const val account =
            """{"unitPreference":"metric","locale":"de","modules":{"illness":true,"seizures":true,"vaccinations":true,"environment":true,"inboundDocuments":true,"profile":true},"features":{"lifeCircumstances":true}}"""
        val instrument = (1..3).joinToString(",", """{"items":[""", """],"locale":"de","validatedLocale":true,"standardDrink":"Ein kleines Bier hat 0,3 Liter.","attribution":"Weltgesundheitsorganisation"}""") { index ->
            """{"stem":"Erfundene Frage $index?","options":[{"value":0,"label":"Nie"},{"value":1,"label":"Selten"},{"value":2,"label":"Manchmal"},{"value":3,"label":"Oft"},{"value":4,"label":"Täglich"}]}"""
        }
    }
}
