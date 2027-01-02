package dev.healthlog.android.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.testing.server.testClient
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.url
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** An invented record of laboratory values and imaging exams, answered below the client. */
class RecordsWorld(state: State = State.many, private val modules: String = """"labs":true,"imaging":true,"inboundDocuments":true""") {
    enum class State { many, none, refused, offline, silent }

    @Volatile
    var state = state
        private set
    private var networkChanged: (NetworkPath) -> Unit = {}
    private val never = CountDownLatch(1)

    /** The connection goes, what was read before stays on the phone. */
    fun goOffline() {
        state = State.offline
        networkChanged(NetworkPath(false))
    }

    /** Lets the requests of [State.silent] go. */
    fun close() {
        never.countDown()
        ServerFeatureMirror.shared.store(null)
    }

    /** `METHOD path body`, for every write. */
    val writes = mutableListOf<String>()

    /** A file for a path, as type and bytes. */
    val files = mutableMapOf<String, Pair<String, ByteArray>>()

    /** An answer of its own for a path or for `METHOD path`, as status and body. */
    val instead = mutableMapOf<String, Pair<Int, String>>()

    /** Holds the answer to every upload until it is let go. */
    @Volatile
    var heldUpload: CountDownLatch? = null

    /** How the uploads are answered, one after the other. After the last one all go through. */
    val uploads = ArrayDeque<Int>()

    @Volatile
    var hasCatalogue = true

    /** The newest reading of a marker says no unit, as after a change of the marker's. */
    @Volatile
    var hasUnstatedUnit = false

    /** Whether the server keeps the layout of the list: then its categories fold. */
    @Volatile
    var hasLayout = false

    /** What the server says to the values of a scan. */
    @Volatile
    var committed = """{"inserted":[{},{},{}],"skipped":[]}"""

    @Volatile
    var ocr = """{"available":true,"mode":"vision","pdfSupported":true}"""

    @Volatile
    var labsOcr = """{"available":true,"reason":null,"onDeviceAllowed":false}"""

    val container: AppContainer = container().also {
        runBlocking {
            it.authStore.bootstrap()
            it.moduleGate.load()
        }
    }

    private fun container(): AppContainer {
        // One shelf for the pages and the stores, as on a phone, and nothing on it from another test. Emptied, not replaced: what a page watches hangs on it.
        UserDefaults.standard.run { keys.forEach(::removeObject) }
        UserDefaults.standard.set("1.51.0", forKey = KnownServerVersion.defaultsKey)
        UserDefaults.standard.set("records.imaging\nrecords.date-only-input\nencounters.questions\npractitioners.suggestions", forKey = ServerFeatureKeys.defaultsKey)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = "https://server.example"
        val rows = OutboxStore.makeInMemory(context, PlainOutboxPayloads())
        val shelf = SWRCache.makeInMemory(context)
        return AppContainer(
            environment = AppEnvironment(baseURL = url(server)!!, bundleID = "dev.healthlog.app", appVersion = "1.8.0", buildNumber = "1"),
            keychain = InMemoryKeychain(
                mapOf(KeychainKey.serverURL to server, KeychainKey.deviceID to "device-1", KeychainKey.authToken to "token", KeychainKey.userID to "user"),
            ),
            defaults = UserDefaults.standard,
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
        val path = request.url.encodedPath.removePrefix("/api/")
        if (state == State.offline) throw IOException("no connection")
        if (state == State.silent && path != "auth/me") never.await(20, TimeUnit.SECONDS)
        val write = request.method != "GET"
        if (write) synchronized(writes) { writes += "${request.method} $path ${Buffer().also { request.body?.writeTo(it) }.readUtf8()}".trim() }
        files[path]?.let { (type, bytes) ->
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("").header("Content-Type", type).body(bytes.toResponseBody(type.toMediaType())).build()
        }
        val isUpload = write && path == "documents/inbound"
        if (isUpload) heldUpload?.await(20, TimeUnit.SECONDS)
        val own = request.url.query?.let { instead["${request.method} $path?$it"] }
            ?: instead["${request.method} $path"]
            ?: instead[path]
            ?: if (isUpload) synchronized(uploads) { uploads.removeFirstOrNull() }?.takeIf { it != 201 }?.let { it to "{}" } else null
        val body = own?.second ?: if (write) written(request.method, path) else read(path)
        val code = own?.first ?: if (path != "auth/me" && state == State.refused) 503 else if (body == null) 404 else if (isUpload) 201 else 200
        val json = if (code in 200..299) """{"data":$body,"error":null}""" else own?.second ?: """{"data":null,"error":"refused"}"""
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").body(json.toResponseBody("application/json".toMediaType())).build()
    }

    private fun read(path: String): String? = when {
        path == "auth/me" -> """{"id":"user","modules":{$modules},"features":{"biomarkerMerge":true},"ai":{"capabilities":{"labsOcr":$labsOcr,"documentAi":{"available":true,"reason":null,"onDeviceAllowed":false}}}}"""
        path == "user/ai-provider" -> """{"provider":null,"aiAvailable":true,"managedBy":"server"}"""
        path == "labs" -> """{"results":[${labs.joinToString(",")}],"meta":{"total":${labs.size},"limit":500,"offset":0}}"""
        path == "labs/overview" -> if (state == State.many) overview else """{"markers":[]}"""
        path == "labs/ocr/capability" -> ocr
        path.startsWith("labs/") -> labs.firstOrNull { "\"id\":\"${path.substringAfterLast("/")}\"" in it }?.dropLast(1)?.plus(
            ""","note":"Nüchtern abgenommen, am Vortag kein Sport.","related":[{"kind":"medication","id":"m1","label":"Vitamin D3","date":null},{"kind":"document","id":"d1","label":"Laborbericht","date":"2026-11-18"}]}""",
        )
        path == "biomarkers" -> if (hasCatalogue) """{"biomarkers":[${if (state == State.many) markers else ""}],"customPanels":["Sportmedizin","Hausarzt"]}""" else null
        path == "settings/module-list-layout" -> if (hasLayout) """{"lists":{"labs":{"groupBy":"category","groupsOpen":"flagged"}}}""" else null
        path == "insights/labs-changes" -> if (state == State.many) changes else """{"present":false}"""
        path == "imaging" -> """{"exams":[${exams.joinToString(",")}]}"""
        path.startsWith("imaging/") -> exams.firstOrNull { "\"id\":\"${path.substringAfterLast("/")}\"" in it }
        path == "documents/inbound" -> """{"documents":[${documents.joinToString(",")}],"nextCursor":null}"""
        path == "documents/inbound/usage" ->
            """{"usedBytes":1000,"quotaBytes":100000000,"maxFileBytes":20971520,"acceptedExtensions":[".pdf",".jpg"],"linkedEpisodes":[],"assistAvailable":false}"""
        else -> null
    }

    private fun written(method: String, path: String): String? = when {
        method == "DELETE" -> """{"deleted":true,"discarded":true}"""
        path == "labs/restore" -> """{"restored":1}"""
        path == "imaging" -> exam("new", "MRI", "2026-11-30", part = "Knie")
        path.startsWith("imaging/") -> exams.first()
        path == "documents/inbound" -> document("up1", "IMAGING", "Neues Bild", "2026-11-20")
        path.endsWith("/merge") -> """{"dryRun":true,"sources":[{"id":"ldl2","name":"LDL direkt","unit":"mg/dl","readingCount":3,"conversion":"none"}],"movedReadings":3,"convertedReadings":0,"adoptedPanel":"Hausarzt"}"""
        path == "labs/ocr/extract" -> scanned
        path == "labs/ocr/commit" -> committed
        path.startsWith("biomarkers") -> marker("ldl", "LDL-Cholesterin", "mg/dl", null, 116.0)
        path.startsWith("labs") -> labs.firstOrNull() ?: lab("new", "INR", 1.0, "", "2026-11-30T08:00:00Z")
        path.startsWith("auth/me") -> """{}"""
        else -> null
    }

    private fun lab(
        id: String, name: String, value: Double?, unit: String, at: String, marker: String? = null, low: Double? = null, high: Double? = null, status: String = "in-range", more: String = "",
    ) = """{"id":"$id","biomarkerId":${marker.json},"panel":"lipids","analyte":"$name","value":$value,"unit":"$unit","referenceLow":$low,"referenceHigh":$high,""" +
        """"takenAt":"$at","source":"MANUAL","hasNote":true,"rangeStatus":"$status","createdAt":"$at","updatedAt":"$at"$more}"""

    private val String?.json get() = if (this == null) "null" else "\"$this\""

    /** Four years of one marker, one that was converted, one in words, one without a unit, one without a name. */
    private val labs: List<String> get() = if (hasUnstatedUnit) listOf(lab("l0", "LDL-Cholesterin", 5.1, "", "2026-11-25T07:15:00Z", "ldl", status = "unknown")) + stated else stated

    private val stated: List<String> = if (state != State.many) emptyList() else listOf(
        lab("l1", "LDL-Cholesterin", 131.0, "mg/dl", "2026-11-18T07:15:00Z", "ldl", null, 116.0, "above"),
        lab("t1", "TSH", 0.034, "mIU/l", "2026-11-18T07:15:00Z", "tsh", 0.4, 4.0, "below"),
        lab("c1", "Kreatinin", 0.93, "mg/dl", "2026-11-18T07:15:00Z", "crea", 0.7, 1.2, more = ""","converted":true,"sourceValue":82,"sourceUnit":"µmol/l","printedReferenceText":"62 - 106""""),
        lab("n1", "Nitrit im Urin", null, "", "2026-11-18T12:00:00.000Z", status = "unknown", more = ""","valueText":"negativ""""),
        lab("i1", "INR", 1.02, "", "2026-11-18T07:15:00Z", null, 0.85, 1.15),
        lab("l2", "LDL-Cholesterin", 124.0, "mg/dl", "2026-10-28T07:10:00Z", "ldl", null, 116.0, "above"),
        lab("l3", "LDL-Cholesterin", 112.0, "mg/dl", "2026-08-12T06:50:00Z", "ldl", null, 116.0),
        lab("l4", "LDL-Cholesterin", 118.0, "mg/dl", "2026-05-04T07:05:00Z", "ldl", null, 116.0, "above"),
        lab("l5", "LDL-Cholesterin", 109.0, "mg/dl", "2026-01-20T07:05:00Z", "ldl", null, 116.0),
        lab("l6", "LDL-Cholesterin", 104.0, "mg/dl", "2025-06-20T07:05:00Z", "ldl", null, 116.0),
        lab("x1", "", 4.1, "mmol/l", "2025-06-20T07:05:00Z", status = "unknown"),
    )

    private fun marker(id: String, name: String, unit: String, low: Double?, high: Double?, more: String = "") =
        """{"id":"$id","name":"$name","unit":"$unit","lowerBound":$low,"upperBound":$high,"panel":"lipids","hasContext":false,"context":null,"createdAt":"","updatedAt":""$more}"""

    private val markers = listOf(
        marker("ldl", "LDL-Cholesterin", "mg/dl", null, 116.0, ""","aliases":["LDL","LDL-C"],"units":[{"unit":"mmol/l","factor":38.67}]"""),
        marker("ldl2", "LDL direkt", "mg/dl", null, 116.0, ""","units":[]"""),
        marker("tsh", "TSH", "mIU/l", 0.4, 4.0, ""","units":[]"""),
        marker("crea", "Kreatinin", "mg/dl", 0.7, 1.2, ""","units":[]"""),
        marker("visus", "Visus, rechtes Auge", "", null, null, ""","hidden":true"""),
    ).joinToString(",")

    private val overview: String
        get() {
            fun entry(key: String, id: String, count: Int) = """{"key":"$key","count":$count,"trend":[],"latest":${labs.first { "\"id\":\"$id\"" in it }}}"""
            return """{"markers":[${if (hasUnstatedUnit) entry("ldl", "l0", 7) else entry("ldl", "l1", 6)},${entry("crea", "c1", 1)},${entry("tsh", "t1", 1)},${entry("name:inr", "i1", 1)},${entry("name:nitrit", "n1", 1)}],"grouped":true,"categories":[
                {"key":"lipids","label":"Fettstoffwechsel","markerKeys":["ldl"],"counts":{"above":1},"status":"above"},
                {"key":"kidney","label":"Niere","markerKeys":["crea"],"counts":{"inRange":1},"status":"in-range"},
                {"key":"thyroid","label":"Schilddrüse","markerKeys":["tsh"],"counts":{"below":1},"status":"below"}]}"""
        }

    private val changes = """{"present":true,"latestDate":"2026-11-18","previousDate":"2026-10-28","generatedAt":"2026-11-30T09:00:00Z","changes":[
        {"analyte":"LDL-Cholesterin","unit":"mg/dl","latest":131,"previous":124,"delta":7,"direction":"up","status":"above"},
        {"analyte":"TSH","unit":"mIU/l","latest":0.034,"previous":0.039,"delta":-0.005,"direction":"down","status":"below"}]}"""

    val scanned = """{"reportDate":"2026-11-24","truncated":{"pages":[2]},"rows":[
        {"analyte":"LDL-Cholesterin","value":128,"unit":"mg/dl","referenceHigh":116,"referenceText":"< 116","biomarkerId":"ldl","markerUnit":"mg/dl","confidence":{"analyte":0.99,"value":0.98,"unit":0.97,"range":0.9}},
        {"analyte":"Kreatinin","value":84,"unit":"µmol/l","referenceLow":62,"referenceHigh":106,"referenceText":"62 - 106","biomarkerId":"crea","markerUnit":"mg/dl","markerUnits":[],"confidence":{"analyte":0.99,"value":0.4,"unit":0.97,"range":0.9}},
        {"analyte":"Nitrit","valueText":"negativ","referenceText":"negativ","confidence":{"analyte":0.95,"value":0.95,"unit":0.9,"range":0.9}},
        {"analyte":"INR","value":1.02,"unit":"1","referenceLow":0.85,"referenceHigh":1.15,"confidence":{"analyte":0.95,"value":0.95,"unit":0.9,"range":0.9}}]}"""

    val scannedInOtherUnit = """{"reportDate":"2026-11-24","rows":[
        {"analyte":"LDL-Cholesterin","value":3.2,"unit":"mmol/l","referenceHigh":3,"referenceText":"< 3,0","biomarkerId":"ldl","markerUnit":"mg/dl","markerUnits":[{"unit":"mmol/l","factor":38.67}],"confidence":{"analyte":0.99,"value":0.98,"unit":0.97,"range":0.9}}]}"""

    private fun exam(id: String, kind: String, day: String, side: String? = null, part: String? = null, place: String? = null, more: String = "") =
        """{"id":"$id","modality":"$kind","performedAt":"${day}T00:00:00.000Z","side":${side.json},"bodyPart":${part.json},"facility":${place.json}$more}"""

    private val exams: List<String> = if (state != State.many) emptyList() else listOf(
        exam(
            "e1", "MRI", "2026-11-12", "RIGHT", "Knie", "Radiologie am Park",
            ""","requestingDoctor":"Praxis für Orthopädie","conclusion":"Innenmeniskus im Hinterhorn mit kleinem Einriss, ohne Verlagerung. Kreuzbänder und Außenbänder regelrecht. Geringer Gelenkerguss. Kein Hinweis auf eine Fraktur. Verlaufskontrolle in sechs Monaten empfohlen, vorher bei zunehmenden Beschwerden.","documents":[{"id":"d1","label":"Befund Knie","date":"2026-11-12","mimeType":"application/pdf"},{"id":"d2","label":"Serie 4","date":"2026-11-12","mimeType":"image/jpeg"},{"id":"d9","redacted":true}]""",
        ),
        exam("e2", "ULTRASOUND", "2026-03-03", part = "Schilddrüse", place = "Hausarztpraxis"),
        exam("e3", "X_RAY", "2025-09-21", "LEFT", "Handgelenk", more = ""","documents":[{"id":"d3","label":"Röntgen","date":"2025-09-21"}]"""),
        exam("e4", "DEXA", "2025-02-10"),
    )

    private fun document(id: String, kind: String, title: String, day: String) =
        """{"id":"$id","kind":"$kind","title":"$title","filename":"$id.pdf","mimeType":"application/pdf","byteSize":120000,"status":"STORED","documentDate":"$day","factCount":0,"pendingCount":0,"conditionLinks":[],"createdAt":"${day}T10:00:00.000Z","updatedAt":"${day}T10:00:00.000Z"}"""

    private val documents: List<String> = if (state != State.many) emptyList() else listOf(
        document("d5", "LAB_RESULT", "Laborbericht", "2026-11-18"),
        document("d1", "IMAGING", "Befund Knie", "2026-11-12"),
        document("d4", "IMAGING", "Mammografie, Vorbefund aus einer anderen Praxis mit langem Namen", "2024-06-02"),
        document("d6", "DISCHARGE_LETTER", "Entlassbrief", "2024-05-01"),
    )
}
