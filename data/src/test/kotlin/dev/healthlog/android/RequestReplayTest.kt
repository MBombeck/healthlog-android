package dev.healthlog.android

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.ChartContextLayout
import dev.healthlog.android.models.ChartContextMarks
import dev.healthlog.android.models.ChartContextWording
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.tracksIntake
import dev.healthlog.android.repositories.BloodPressureTimeOfDayRepository
import dev.healthlog.android.repositories.ChartContextRepository
import dev.healthlog.android.repositories.InsightsTargetsRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MedicationsRepository.IntakePatch
import dev.healthlog.android.repositories.MedicationsRepository.PatchField
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.repositories.SyncStateRepository
import dev.healthlog.android.repositories.availableKinds
import dev.healthlog.android.repositories.bloodPressureDailySeries
import dev.healthlog.android.repositories.compliance
import dev.healthlog.android.repositories.complianceSummary
import dev.healthlog.android.repositories.courses
import dev.healthlog.android.repositories.listLayout
import dev.healthlog.android.repositories.logIntakeReturningSlot
import dev.healthlog.android.repositories.medication
import dev.healthlog.android.repositories.recent
import dev.healthlog.android.repositories.recordFromReminderReturningReceipt
import dev.healthlog.android.repositories.series
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.LoginOutcome
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.services.fetchServerVersion
import dev.healthlog.android.services.registrationStatus
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.runBlocking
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The flows of `tools/requests/Sources/requests/main.swift` in Kotlin, against
 * the answers iOS got. Each has to send the same requests, method, path, query,
 * headers and body, and has to read the same things.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RequestReplayTest {
    @get:Rule
    val server = TestServer()

    private val slot: Instant = Instant.parse("2026-12-23T06:00:00Z")
    private val now: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private val key = IdempotencyKey(raw = "00000000-0000-4000-8000-000000000001")
    private val operation: UUID = UUID.fromString("00000000-0000-4000-8000-0000000000AA")
    private val language = Locale.getDefault()
    private val said = mutableListOf<String>()

    @Before
    fun holdTheMoment() {
        Locale.setDefault(Locale.US)
        HLClock.hold(now, ZoneId.of("Europe/Berlin"))
    }

    @After
    fun letGo() {
        HLClock.release()
        Locale.setDefault(language)
    }

    @Test
    fun `the list of medications`() = flow("medications.list") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        for (row in repo.list()) say(row.id, row.name, row.dose, row.active, row.tracksIntake, row.schedule.entries.size)
        for (row in repo.todayIntakes()) say(row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt))
        tryOrNull { repo.compliance(days = CacheKey.complianceWindowDays) }
        val layout = repo.listLayout()
        say(layout.version, layout.order.joinToString(","), layout.updatedAt ?: "-")
        for (row in repo.complianceSummary()) say(row.medicationId, row.compliance7.rate, row.compliance30.rate)
    }

    @Test
    fun `one medication`() = flow("medications.detail") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        val id = repo.list().first().id
        val glp1 = repo.glp1Details(medicationID = id)
        val change = glp1.doseChanges.first()
        say(change.doseValue, change.doseUnit, wire(change.effectiveFrom), glp1.recentIntakes.size, glp1.inventory?.pensRemaining ?: 0)
        for (row in repo.intakeHistory(medicationID = id, limit = 30, offset = 0).events) {
            say(row.id, row.skipped, wire(row.scheduledFor), wire(row.takenAt))
        }
        val adherence = repo.compliance(medicationID = id)
        say(adherence.isApplicable, adherence.compliance7.rate, adherence.compliance30.rate)
        for (row in repo.doseHistory(medicationID = id, now = now).rows) {
            say(row.id, row.kind, wire(row.at), row.status?.rawValue ?: "-", wire(row.intake?.takenAt))
        }
        val boxes = MedicationTherapyLogRepository(w.api).inventoryList(medicationID = id)
        for (box in boxes.items) {
            say(
                box.id, box.state, box.unitsTotal ?: -1.0, box.unitsRemaining ?: -1.0, box.containerType?.rawValue ?: "-",
                wire(box.printedExpiry),
            )
        }
        say(boxes.summary?.dosesRemaining ?: -1.0, boxes.meta.total)
        val courses = repo.courses(medicationID = id)
        for (course in courses.courses) {
            say(course.id, course.startsOn, course.endsOn ?: "-", wire(course.endedAt), course.status?.rawValue ?: "-")
        }
        say(courses.canStartCourse)
        tryOrNull { repo.medication(id = id) }
    }

    @Test
    fun `a dose taken`() = flow("intake.take") { w, _ ->
        MedicationsRepository(w.api, w.outbox)
            .record("intake-1", IntakeStatus.taken, takenAt = slot, injectionSite = InjectionSite.abdomenLeftUpper, idempotencyKey = key)
    }

    @Test
    fun `a dose skipped`() = flow("intake.skip") { w, _ ->
        MedicationsRepository(w.api, w.outbox)
            .record("intake-1", IntakeStatus.skipped, takenAt = now, injectionSite = InjectionSite.abdomenLeftUpper, idempotencyKey = key)
    }

    @Test
    fun `a dose for later`() = flow("intake.snooze") { w, _ ->
        MedicationsRepository(w.api, w.outbox).record("intake-1", IntakeStatus.snoozed, takenAt = now, idempotencyKey = key)
    }

    @Test
    fun `a dose taken that has no row`() = flow("intake.takeWithoutRow") { w, _ ->
        MedicationsRepository(w.api, w.outbox).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = slot, status = IntakeStatus.taken, takenAt = slot, operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose skipped that has no row`() = flow("intake.skipWithoutRow") { w, _ ->
        MedicationsRepository(w.api, w.outbox).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = slot, status = IntakeStatus.skipped, takenAt = now, operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose two hours early`() = flow("intake.takeEarly") { w, _ ->
        MedicationsRepository(w.api, w.outbox).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = now.addingTimeInterval(2.0 * 3600), status = IntakeStatus.taken, takenAt = now,
            operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose nine hours early`() = flow("intake.takeFarAhead") { w, _ ->
        MedicationsRepository(w.api, w.outbox).recordFromReminderReturningReceipt(
            "med-1", scheduledFor = now.addingTimeInterval(9.0 * 3600), status = IntakeStatus.taken, takenAt = now,
            operationID = operation, idempotencyKey = key,
        )
    }

    @Test
    fun `a dose entered by hand`() = flow("intake.logFree") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        repo.logIntakeReturningSlot("med-1", slot, slot, skipped = false, doseTaken = " 5 mg ", operationID = operation, idempotencyKey = key)
        repo.logIntakeReturningSlot("med-1", null, now, skipped = false, extraDose = true, operationID = operation, idempotencyKey = key)
        repo.logIntakeReturningSlot("med-1", slot, null, skipped = true, operationID = operation, idempotencyKey = key)
    }

    @Test
    fun `a dose corrected`() = flow("intake.correct") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        for (
            patch in listOf(
                IntakePatch(status = "taken", takenAt = slot, skipped = false),
                IntakePatch(status = "skipped", skipped = true, takenAt = PatchField.Null),
                IntakePatch(takenAt = PatchField.Value(now)),
                IntakePatch(forceSlotInstant = PatchField.Value(slot)),
                IntakePatch(forceSlotInstant = PatchField.Null),
            )
        ) {
            repo.updateIntake("med-1", "intake-1", patch)
        }
        repo.deleteIntake("med-1", "intake-1")
    }

    @Test
    fun `a medication added, changed, archived and deleted`() = flow("medication.edit") { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        val schedule = MedicationScheduleDTO(
            windowStart = "08:00", windowEnd = "09:00", label = "morning", dose = "10 mg", timesOfDay = listOf("08:00"),
        )
        repo.create(
            MedicationsRepository.MedicationCreate(
                name = "Lisinopril", dose = "10 mg", active = true, schedules = listOf(schedule), startsOn = "2026-12-23",
            ),
        )
        repo.update("med-1", MedicationsRepository.MedicationPatch(name = "Lisinopril", dose = "20 mg"))
        repo.update("med-1", MedicationsRepository.MedicationPatch(active = false))
        repo.delete("med-1")
    }

    @Test
    fun `the page of the blood pressure`() = flow("bloodPressure.chart") { w, _ ->
        val measurements = MeasurementsRepository(w.api)
        val insights = MetricInsightsRepository(w.api)
        for (point in measurements.series(MetricKind.bloodPressure, days = 30).points) {
            say(point.id, wire(point.at), point.value, point.secondary ?: 0.0)
        }
        for (row in measurements.recent(MetricKind.bloodPressure, limit = 400)) {
            say(row.kind.rawValue, wire(row.recordedAt), row.value.primaryComponent, row.source.rawValue)
        }
        val status = insights.fetch(MetricKind.bloodPressure, locale = "en")
        say(status?.text ?: "-", status?.hasProvider ?: false, status?.cached ?: false, wire(status?.updatedAt))
        val summary = insights.summary(MetricKind.bloodPressure)
        say(
            summary?.count ?: 0, summary?.mean ?: 0.0, summary?.slope30?.slope ?: 0.0, summary?.slope30?.direction?.rawValue ?: "-",
            summary?.avg30LastYear ?: 0.0,
        )
        val trend = insights.rangeTrend(MetricKind.bloodPressure, windowDays = 30)
        say(trend?.trend?.rawValue ?: "-", trend?.delta ?: 0.0, trend?.deltaPct ?: 0.0, trend?.unit ?: "-")
        for (part in BloodPressureTimeOfDayRepository(w.api).fetch(days = 30).parts) {
            say(part.part.rawValue, part.startHour, part.endHour, part.readingCount, part.systolic ?: 0, part.diastolic ?: 0)
        }
        tryOrNull { measurements.bloodPressureDailySeries(BloodPressureTimeOfDay.Part.morning, from = slot, to = now) }
        val context = ChartContextRepository(w.api).fetch()
        for (days in listOf(30, 365)) {
            sayMarks(
                ChartContextLayout.resolve(
                    context, window = now.addingTimeInterval(-days * 86400.0)..now, rangeDays = days, showCycle = true,
                    timeZone = ZoneId.of("Europe/Berlin"),
                ),
            )
        }
        val targets = InsightsTargetsRepository(w.api).fetch()
        for (target in targets.targets) {
            say(
                target.type, target.current ?: 0.0, target.average30 ?: 0.0, target.trend?.rawValue ?: "-", target.range?.min ?: 0.0,
                target.range?.max ?: 0.0, target.daysInRange7d,
            )
            say(
                target.consistency7d.joinToString(",") { it?.rawValue ?: "-" }, target.direction?.direction?.rawValue ?: "-",
                target.direction?.basis?.rawValue ?: "-", target.trendSentiment?.rawValue ?: "-",
            )
        }
        say(targets.bpDiastolic?.average30 ?: 0.0, targets.pageSummary.totalTargets, targets.profile?.heightCm ?: 0.0)
        say(measurements.availableKinds().map { it.rawValue }.sorted().joinToString(","))
    }

    @Test
    fun `the account`() = flow("account.profile") { w, _ ->
        val settings = SettingsRepository(w.api)
        val profile = settings.profile()
        say(profile.username ?: "", profile.displayName ?: "", profile.timezone ?: "", profile.heightCm ?: 0.0)
        val prefs = settings.authMeServerPrefs()
        say(prefs.unitPreference ?: "", prefs.glucoseUnit ?: "", prefs.timezone ?: "")
        say(w.api.fetchServerVersion().version)
        val state = SyncStateRepository(w.api).handshake()
        say(
            state.userId, state.timezone, wire(state.lastSyncedAt), wire(state.serverNow), state.measurements.liveCount,
            wire(state.medications?.lastUpdatedAt), wire(state.intakes?.lastUpdatedAt), state.intakes?.liveCount ?: -1,
        )
    }

    @Test
    fun `signing out`() = flow("account.signOut") { w, _ -> w.auth.logout() }

    @Test
    fun `signing in with a password`() = flow("signIn.password", signedIn = false) { w, asked -> signIn(w, asked) }

    @Test
    fun `signing in with a second factor`() = flow("signIn.secondFactor", signedIn = false) { w, asked -> signIn(w, asked) }

    private suspend fun signIn(w: World, asked: List<JsonObject>) {
        val outcome = w.auth.login(asked[0].body("email"), asked[0].body("password"))
        if (outcome is LoginOutcome.MfaRequired) {
            w.auth.verifyMFA(outcome.ticket, MfaMethod.totp, code = "123456", rememberDevice = true)
            w.auth.verifyMFA(outcome.ticket, MfaMethod.recovery, code = "abcd-efgh")
        }
        say(w.keychain.getString(KeychainKey.userID).orEmpty(), w.keychain.getString(KeychainKey.userDisplayName).orEmpty())
    }

    @Test
    fun `signing in through the browser`() = flow("signIn.browser", signedIn = false) { w, _ ->
        w.auth.registrationStatus()
        w.auth.oidcStatus()
        w.auth.webLoginAvailable()
        w.auth.webLoginTokenExchange(code = "hlh_code", codeVerifier = "verifier-1")
    }

    @Test
    fun `signing in with an identity provider`() = flow("signIn.identityProvider", signedIn = false) { w, _ ->
        w.auth.oidcNativeTokenExchange(code = "hlh_code", codeVerifier = "verifier-1")
    }

    @Test
    fun `a new account`() = flow("signIn.register", signedIn = false) { w, asked ->
        val body = asked[0]
        w.auth.register(body.body("email"), body.body("username"), body.body("password"), inviteToken = body.body("inviteToken"))
    }

    @Test
    fun `renewing the session`() = flow("session.refresh") { w, _ -> w.auth.refresh() }

    // MARK: - The recording

    private fun JsonObject.body(name: String): String = getValue("body").jsonObject.getValue(name).jsonPrimitive.content

    private fun flow(name: String, signedIn: Boolean = true, run: suspend (World, List<JsonObject>) -> Unit) = runBlocking {
        val text = checkNotNull(javaClass.getResource("/requests/$name.json")).readText()
        val recording = Json.parseToJsonElement(text).jsonObject
        val exchanges = recording.getValue("exchanges").jsonArray.map { it.jsonObject }
        val left = exchanges.toMutableList()
        server.answer = { request ->
            // The world of iOS answers by the address. The same one twice is answered in order.
            val match = synchronized(left) { left.firstOrNull { address(it) == address(request) }?.also { left.remove(it) } }
            if (match == null) Answer(599) else Answer(match.getValue("status").jsonPrimitive.int, bytes(match.getValue("response")))
        }
        val world = World(server, signedIn)
        run(world, exchanges)
        world.auth.revokeTask?.join()
        assertEquals(exchanges.map(::expected).sorted().joinToString("\n"), server.requests.map(::sent).sorted().joinToString("\n"))
        assertEquals(recording.getValue("said").jsonArray.joinToString("\n") { it.jsonPrimitive.content }, said.joinToString("\n"))
    }

    private fun bytes(response: JsonElement): String = if (response is JsonNull) "" else response.toString()

    private fun address(exchange: JsonObject): String {
        val query = exchange.getValue("query").jsonArray.joinToString("&") { item ->
            item.jsonArray.joinToString("=") { it.jsonPrimitive.content }
        }
        return "${exchange.getValue("method").jsonPrimitive.content} ${exchange.getValue("path").jsonPrimitive.content}?$query"
    }

    private fun address(request: RecordedRequest): String {
        val url = request.url
        val query = (0 until url.querySize).joinToString("&") { index ->
            val name = url.queryParameterName(index)
            // Random on every run, like the keys below.
            "$name=${if (name == "code_challenge") "*" else url.queryParameterValue(index).orEmpty()}"
        }
        return "${request.method} ${url.encodedPath}?$query"
    }

    private fun expected(exchange: JsonObject): String {
        val headers = exchange.getValue("headers").jsonObject.map { (name, value) -> name.lowercase() to value.jsonPrimitive.content }
        return line(address(exchange), headers, exchange.getValue("body"))
    }

    private fun sent(request: RecordedRequest): String {
        val headers = request.headers.map { (name, value) -> name.lowercase() to value }.filter { it.first !in transport }
            .map { (name, value) -> name to if (name == "idempotency-key" && value != key.raw && value.isNotEmpty()) "*" else value }
        val body = request.body?.utf8().orEmpty()
        return line(address(request), headers, if (body.isEmpty()) JsonNull else Json.parseToJsonElement(body))
    }

    private fun line(address: String, headers: List<Pair<String, String>>, body: JsonElement): String =
        "$address\n    ${headers.sortedBy { it.first }.joinToString { "${it.first}: ${it.second}" }}\n    ${canonical(body)}"

    /** One text for equal contents: keys in order, 1 and 1.0 the same. */
    private fun canonical(element: JsonElement): String = when (element) {
        is JsonObject -> element.toSortedMap().entries.joinToString(",", "{", "}") { "${it.key}:${canonical(it.value)}" }
        is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
        is JsonNull -> "null"
        is JsonPrimitive -> if (element.isString) element.toString() else element.content.toDoubleOrNull()?.toString() ?: element.content
    }

    /** `"\(value)"` */
    private fun say(vararg values: Any) {
        said += values.joinToString("|") { if (it is Double) it.swiftDescription() else it.toString() }
    }

    private fun wire(date: Instant?): String = date?.let(::iso8601) ?: "-"

    private fun sayMarks(marks: ChartContextMarks?) {
        if (marks == null) return say("no marks")
        for (line in marks.lines) say("line", line.id, wire(line.at))
        for (area in marks.areas) say("area", area.id, wire(area.range.start), wire(area.range.endInclusive))
        for (phase in marks.phases) say("phase", phase.id, phase.phase.rawValue, wire(phase.range.start), wire(phase.range.endInclusive))
        say("cycle", marks.hasCycle)
        for (group in marks.groups(plotWidth = 320.0, minimumGap = 44.0)) say("group", group.id, (group.position * 1000).rounded())
        for (anchor in marks.anchors) say("link", ChartContextWording.link(anchor.entry)?.recordID ?: "-", ChartContextWording.day(anchor.entry))
    }

    private companion object {
        /** What the connection adds. Which app is calling differs on purpose, see `APIClientTest`. */
        val transport = setOf("host", "connection", "accept-encoding", "content-length", "user-agent")
    }
}
