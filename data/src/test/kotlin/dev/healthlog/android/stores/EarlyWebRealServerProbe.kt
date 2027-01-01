package dev.healthlog.android.stores

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.services.*
import dev.healthlog.android.testing.server.DoseServer
import dev.healthlog.android.context
import dev.healthlog.android.models.*
import dev.healthlog.android.repositories.*
import dev.healthlog.android.stores.MedicationsStore.WriteOutcome
import dev.healthlog.android.util.*
import dev.healthlog.android.widgetshared.*
import java.net.HttpURLConnection
import java.time.*
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import mockwebserver3.RecordedRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EarlyWebRealServerProbe {
    @get:Rule val server = TestServer()
    @get:Rule val folder = TemporaryFolder()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var isDown = false
    private var losesAnswers = false
    private var writes = 0
    private val sent = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val said = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var skew = 0L

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private fun forward(request: RecordedRequest): Answer {
        if (isDown) return Answer(503)
        if (request.method != "GET" && "intake" in request.target) sent += request.target.substringBefore("?").substringAfterLast("/") + " " + listOf("scheduledFor", "forceSlotInstant", "extraDose").filter { "\"$it\":" in request.body?.utf8().orEmpty() && "\"$it\":null" !in request.body?.utf8().orEmpty() }
        val c = java.net.URL("http://127.0.0.1:55981" + request.target).openConnection() as HttpURLConnection
        c.requestMethod = request.method.let { if (it == "PATCH") "POST" else it }
        for ((n, v) in request.headers) if (n.lowercase() !in setOf("host", "content-length", "connection", "accept-encoding")) c.setRequestProperty(n, v)
        val body = request.body
        if (body != null && body.size > 0) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val status = c.responseCode
        val text = (if (status < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        if (request.method != "GET") { writes += 1; if (losesAnswers) return Answer.lost }
        if (request.method != "GET" && "intake" in request.target) said += "$status " + Regex("\"(status|reason|errorCode|alreadyTaken|slotInstant)\":(\"[^\"]*\"|[a-z]+)").findAll(text).joinToString(" ") { it.value }
        return Answer(status, text)
    }

    @Test
    fun probe() {
        Dispatchers.setMain(main)
        LocaleFormats.current = IcuFormats
        HLClock.release()
        server.answer = ::forward
        try {
            runBlocking { withContext(Dispatchers.Main) { all() } }
        } finally { letGoOfMain(); main.close() }
    }

    /** What a person does in the web app: the same account, its own session. */
    private fun web(method: String, path: String, body: String? = null): String {
        val u = "http://127.0.0.1:55981"
        val args = mutableListOf("curl", "-sS", "-b", "../jar", "-X", method, "-H", "Origin: $u", "-H", "Content-Type: application/json", u + path)
        if (body != null) args += listOf("-d", body)
        return ProcessBuilder(args).redirectErrorStream(true).start().inputStream.use { it.readBytes().decodeToString() }
    }

    private suspend fun all() {
        val world = World(server, signedIn = false)
        val session = world.auth.login("tester@example.org", "correct horse battery")
        val zone = ZoneId.of(java.io.File("../zone").readText().trim())
        val version = org.json.JSONObject(web("GET", "/api/version")).getJSONObject("data")
        val features = version.getJSONArray("features").let { all -> List(all.length()) { all.getString(it) } }
        println("PROBE server ${version.getString("version")} ${version.optString("buildSha")} zone $zone")
        // As the app reads it from this server, nothing claimed.
        val defaults = InMemoryUserDefaults().also { MedicationCapabilities.record(MedicationCapabilities.flags(features), it); KnownServerVersion.record(ServerVersionInfo(version.getString("version")), it) }
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val ledger = ResolvedDoseLedger(folder.newFile().also { it.delete() })
        val repo = MedicationsRepository(world.api, world.outbox, swr, ledger, defaults)
        val store = MedicationsStore(repo, swr, resolvedDoseLedger = ledger, capabilityDefaults = defaults).also { it.profileTimeZoneProvider = { zone }; it.derivedIntakeSynthesisEnabledProvider = { false } }
        val user = (session as dev.healthlog.android.services.LoginOutcome.Session).session.user.id
        val replay = OutboxReplayService(outbox = world.outbox, medicationsRepo = repo, currentUserProvider = { user }, clock = { Instant.now().plusSeconds(skew) }, pause = {})
        val told = mutableListOf<MedicationAlreadyTaken>()
        val givenUp = mutableListOf<OutboxDiscardNotice>()
        replay.setAlreadyTakenNotifier { told += it }
        replay.attachDiscardSink { givenUp += it }
        suspend fun drain() = repeat(3) { skew += 7200; replay.runOnce(); while (replay.isRunning) delay(20) }
        store.load(force = true)
        println("PROBE loaded ${store.medications.size}")
        val problems = mutableListOf<String>()
        // name: way, with or without the web, days between, minutes early
        for (id in store.medications.sortedBy { it.name }.map { it.id }) {
            val med = store.medications.single { it.id == id }
            val (way, wait, _, minutes) = med.name.split("-")
            val due = (med.nextDueAt ?: Instant.EPOCH).let { next -> store.todayIntakes.firstOrNull { it.medicationId == id && it.status == IntakeStatus.pending }?.scheduledAt ?: next }
            suspend fun takes() = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null && Duration.between(it.takenAt, Instant.now()).toHours() < 30 }.map { "${it.scheduledFor}/${it.takenAt}" }.sorted()
            delay(3000)
            told.clear(); givenUp.clear(); skew = 0; sent.clear(); said.clear()
            try {
                val tap = if (wait.startsWith("late")) due.plusSeconds(wait.removePrefix("late").toLong() * 60) else Instant.now()
                val inTheWeb = due.minusSeconds(minutes.toLong() * 60)
                val rows = org.json.JSONObject(web("GET", "/api/medications/intake?scope=today")).getJSONArray("data")
                val row = (0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.getString("medicationId") == id && Instant.parse(it.optString("scheduledAt").ifEmpty { it.getString("scheduledFor") }) == due }
                val rowId = checkNotNull(row.singleOrNull()) { "rows of today: $rows".take(700) }.getString("id")
                isDown = true
                val queued = if (way == "form") store.logIntakeFree(id, takenAt = tap, skipped = false, scheduledFor = due).javaClass.simpleName
                else runCatching { repo.recordFromReminderReturningReceipt(id, due, IntakeStatus.taken, tap, idempotencyKey = IdempotencyKey()) }.exceptionOrNull()?.javaClass?.simpleName
                // On its row; a server that refuses that is asked the other ways the web has.
                val ways = listOf(
                    "row" to { web("POST", "/api/medications/intake", """{"intakeId":"$rowId","status":"taken","takenAt":"$inTheWeb"}""") },
                    "row pinned" to { web("POST", "/api/medications/intake", """{"intakeId":"$rowId","status":"taken","takenAt":"$inTheWeb","forceSlotInstant":"$due"}""") },
                    "form pinned" to { web("POST", "/api/medications/$id/intake", """{"takenAt":"$inTheWeb","forceSlotInstant":"$due"}""") },
                    "form" to { web("POST", "/api/medications/$id/intake", """{"takenAt":"$inTheWeb","scheduledFor":"$due"}""") },
                )
                isDown = false
                var ticked = ""
                for ((by, go) in if (wait != "alone") ways else emptyList()) {
                    val answer = go()
                    ticked += if ("\"error\":null" in answer) "$by ok" else "$by " + Regex("\"errorCode\":\"([^\"]*)").find(answer)?.groupValues?.get(1) + ", "
                    if ("\"error\":null" in answer) break
                }
                val before = takes()
                if (wait != "alone") if (before.size != 1 || !before.single().startsWith("$due/")) problems += "${med.name}: not one dose on its slot after the web ($ticked): $before"
                drain(); delay(1000)
                val after = takes()
                val all = repo.intakeHistory(medicationID = id, limit = 50).events.filter { it.takenAt != null || it.skipped }.map { "${it.scheduledFor}/${it.takenAt ?: "skipped"}" }.sorted()
                val held = world.outbox.unsentEntries()
                println("PROBE ${med.name} due $due web $inTheWeb [$ticked] phone $tap (${Duration.between(tap, due).toMinutes()} ahead) $queued sent $sent said $said told ${told.size} given up ${givenUp.map { it.reason }} held ${held.size} doses ${after.size} $after all $all")
                if (after.size != 1) problems += "${med.name}: ${after.size} doses without a question"
                if (held.isNotEmpty()) {
                    // The person sends it again from the list.
                    val near = repo.doseHistory(id, from = due.minusSeconds(86400), to = due.plusSeconds(86400)).rows
                    println("PROBE ${med.name} history near the slot: ${near.map { "${it.at} adHoc=${it.isAdHoc} taken=${it.intake?.takenAt} auto=${it.intake?.autoRecorded}" }}")
                    sent.clear(); said.clear(); told.clear()
                    replay.resendUnsent(held.map { it.id }); drain(); delay(1000)
                    val again = takes()
                    println("PROBE ${med.name} sent again by hand: sent $sent said $said told ${told.size} held ${world.outbox.unsentEntries().map { it.toString().take(160) }} doses ${again.size}")
                    if (again.size != 1) problems += "${med.name}: ${again.size} doses after sending again"
                    world.outbox.unsentEntries().forEach { replay.discardUnsent(it.id) }
                }
            } catch (error: Throwable) { problems += "${med.name}: $error" }
        }
        println("PROBE problems: ${problems.size}")
        problems.forEach { println("PROBE WRONG $it") }
        assertEquals(emptyList<String>(), problems)
    }
}
