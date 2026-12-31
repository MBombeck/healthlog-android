// Runs the repositories and the sign-in of iOS and keeps every request they
// send, with the answer they got and what they made of it.
import Foundation
@testable import HealthLogCore

// Fixed, so the bodies are the same on every run and on both platforms.
let slot = Date(timeIntervalSince1970: 1_798_005_600) // 2026-12-23T06:00:00Z
let now = Date(timeIntervalSince1970: 1_798_012_800) // 2026-12-23T08:00:00Z
let key = IdempotencyKey(raw: "00000000-0000-4000-8000-000000000001")
let operation = UUID(uuidString: "00000000-0000-4000-8000-0000000000AA")!

final class World {
    let keychain = MemoryKeychain()
    let api: APIClient
    let outbox: OutboxQueue
    let auth: AuthService
    var refreshes = 0
    init(signedIn: Bool) throws {
        try keychain.setString("https://uitest.hermetic.local", forKey: KeychainKey.serverURL)
        try keychain.setString("device-1", forKey: KeychainKey.deviceID)
        if signedIn {
            try keychain.setString("bearer-1", forKey: KeychainKey.authToken)
            try keychain.setString("refresh-1", forKey: KeychainKey.refreshToken)
            try keychain.setString("hermetic-user", forKey: KeychainKey.userID)
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Recorder.self]
        let environment = AppEnvironment(baseURL: URL(string: "https://uitest.hermetic.local"), bundleID: "dev.healthlog.app", appVersion: "1.7.0", buildNumber: "1")
        api = APIClient(environment: environment, keychain: keychain, sessionConfiguration: configuration)
        let keychain = keychain
        outbox = try OutboxQueue(inMemory: true, currentOwnerProvider: { keychain.getString(forKey: KeychainKey.userID) }, currentAuthTokenProvider: { keychain.getString(forKey: KeychainKey.authToken) })
        auth = AuthService(api: api, keychain: keychain, passkey: NoPasskey())
    }

    /// The outbox seals its rows with a key of the Keychain, which a program without an app has none of.
    func prepare() async { await outbox.useCipher(OutboxPayloadCipher(keychain: keychain)) }
}

var flows: [[String: Any]] = []
let sent = { (json: String) in (200, #"{"data":\#(json),"error":null}"#) }
let saved = #"{"id":"intake-1","medicationId":"med-1","scheduledFor":"2026-12-23T06:00:00.000Z","takenAt":"2026-12-23T06:00:00.000Z","status":"taken","skipped":false,"syncVersion":3,"slotInstant":"2026-12-23T06:00:00.000Z"}"#
let medication = #"{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"notificationsEnabled":true,"schedules":[]}"#

/// What the iOS code made of the answers, one line per thing.
nonisolated(unsafe) var said: [String] = []
func say(_ values: Any...) { said.append(values.map { "\($0)" }.joined(separator: "|")) }
func wire(_ date: Date?) -> String { date.map { ISO8601DateFormatter().string(from: $0) } ?? "-" }

func flow(_ name: String, signedIn: Bool = true, answers: @escaping (String, String) -> (Int, String)? = { _, _ in nil }, _ run: @MainActor (World) async throws -> Void) async {
    Recorder.exchanges = []
    said = []
    Recorder.answers = answers
    var failure: String?
    do {
        let world = try World(signedIn: signedIn)
        await world.prepare()
        do { try await run(world) } catch { failure = "\(error)" }
        await world.auth.revokeTask?.value
    } catch { failure = "setup \(error)" }
    try? await Task.sleep(for: .milliseconds(50))
    if let failure { FileHandle.standardError.write(Data("\(name): \(failure)\n".utf8)) }
    let exchanges = Recorder.exchanges.map { e -> [String: Any] in
        ["method": e.method, "path": e.path, "query": e.query, "headers": e.headers, "body": e.body, "status": e.status, "response": e.response]
    }
    flows.append(["flow": name, "moment": wire(moment), "exchanges": exchanges, "said": said])
}

/// Reads the world leaves empty, answered as `docs/api/openapi.yaml` describes them. Each list holds a row nobody can read.
let reads: (String, String) -> (Int, String)? = { _, path in
    switch path {
    case "/api/medications/layout": sent(#"{"version":1,"order":["mkshot-med-naproxen","mkshot-med-lisinopril"],"updatedAt":"2026-12-20T08:00:00.000Z"}"#)
    case "/api/medications/mkshot-med-lisinopril/glp1":
        sent(#"{"doseChanges":[{"id":"dose-1","effectiveFrom":"2026-12-01T00:00:00.000Z","doseValue":1.5,"doseUnit":"mg","note":null}],"recentIntakes":[{"takenAt":"2026-12-20T08:00:00.000Z","injectionSite":"ABDOMEN_LEFT_UPPER"},{"takenAt":null}],"inventory":{"pensRemaining":2,"dosesRemaining":7,"weeksOfSupply":7,"lowStock":false}}"#)
    case "/api/medications/mkshot-med-lisinopril/dose-history":
        sent(#"{"from":"2025-12-22T08:00:00.000Z","to":"2026-12-23T08:00:00.000Z","family":"daily","hasExpectedSlots":true,"rows":[{"kind":"slot","at":"2026-12-22T07:00:00.000Z","timeOfDay":"08:00","status":"taken_late","intake":{"id":"intake-1","scheduledFor":"2026-12-22T07:00:00.000Z","takenAt":"2026-12-22T09:30:00.000Z","skipped":false,"source":"WEB"}},{"kind":"ad_hoc","at":"2026-12-21T12:00:00.000Z","status":"later_word","intake":{"scheduledFor":"2026-12-21T12:00:00.000Z","takenAt":"2026-12-21T12:00:00.000Z","skipped":false}}]}"#)
    case "/api/medications/mkshot-med-lisinopril/inventory":
        sent(#"{"items":[{"id":"box-1","userId":"hermetic-user","medicationId":"mkshot-med-lisinopril","state":"IN_USE","unitsTotal":100,"unitsRemaining":41.5,"containerType":"BLISTER","printedExpiry":"2027-06-30T00:00:00.000Z"},{"id":"box-2","state":"ACTIVE","dosesTotal":4,"unitsRemaining":null,"containerType":"SPRAY"}],"summary":{"unitsRemaining":41.5,"unitsTotal":104,"dosesRemaining":41.5,"dosesTotal":104,"expiredUnits":0},"meta":{"total":2}}"#)
    case "/api/medications/mkshot-med-lisinopril/courses":
        sent(#"{"courses":[{"id":"course-1","startsOn":"2026-01-05","endsOn":"2026-02-05","endedAt":"2026-02-05T18:00:00.000Z","status":"ENDED"},{"endsOn":"2026-01-01"},{"id":"course-2","startsOn":"2026-12-01","endsOn":null,"status":"LATER_WORD"}],"canStartCourse":true}"#)
    case "/api/insights/blood-pressure-status": sent(#"{"hasProvider":true,"text":"Your readings are steady.","cached":true,"updatedAt":"2026-12-23T04:00:00.000Z"}"#)
    case "/api/insights/comprehensive":
        sent(#"{"summaries":{"BLOOD_PRESSURE_SYS":{"count":47,"latest":126,"mean":123.4,"slope30":{"slope":-0.12,"direction":"DOWN","confidence":0.61},"avg30LastYear":131.5},"PULSE":{"count":"many"}}}"#)
    case "/api/measurements?partOfDay":
        sent(#"{"measurements":[{"value":131.5,"measuredAt":"2026-12-22T00:00:00.000Z"},{"value":128,"measuredAt":"2026-12-21T00:00:00.000Z"}],"meta":{"partOfDay":"morning"}}"#)
    case "/api/analytics/range": sent(#"{"range":"30d","windowDays":30,"delta":-3.4,"deltaPct":-2.7,"trend":"down","unit":"mmHg"}"#)
    case "/api/insights/context":
        sent(#"{"today":"2026-12-23","medications":[{"id":"mark-1","medicationId":"med-1","kind":"start","date":"2026-12-01","estimated":false,"name":"Lisinopril","dose":null,"href":"/medications/med-1?tab=history"},{"id":"mark-2","medicationId":"med-1","kind":"doseChange","date":"2026-12-01","estimated":false,"name":"Lisinopril","dose":"5 mg","href":"/medications/med-1"},{"id":"mark-3","medicationId":"med-1","kind":"doseChange","date":"2026-12-23","estimated":false,"name":"Lisinopril","dose":"10 mg","href":"/medications/med-1"},{"id":"mark-4","medicationId":"med-2","kind":"laterWord","date":"2026-12-10","estimated":false,"name":"Naproxen","href":"/medications/med-2"},{"id":"mark-5","medicationId":"med-2","kind":"stop","date":"2026-10-10","estimated":true,"name":"Naproxen","href":"/medications/med-2"}],"illnesses":[{"id":"illness-1","start":"2026-12-20","end":null,"label":"Cold","href":"/illness/illness-1"},{"id":"illness-2","start":"2026-11-20","end":"2026-11-25","label":"Flu","href":"//elsewhere/illness-2"}],"cyclePhases":[{"phase":"LUTEAL","start":"2026-12-05","end":"2026-12-18"}]}"#)
    case "/api/insights/targets":
        sent(#"{"targets":[{"type":"BLOOD_PRESSURE_SYS","label":"Systolic","current":126,"average30":123.4,"trend":"stable","unit":"mmHg","range":{"min":90,"max":130},"classification":{"category":"Normal","color":"green"},"source":"ESH","daysInRange7d":5,"daysLogged7d":6,"daysInRange30d":20,"daysLogged30d":25,"lastMetGoalAt":null,"streakDays":3,"insufficientData":false,"consistency7d":["in","near",null,"laterWord","out","in","in"],"direction":{"direction":"up-bad","basis":"laterWord"},"trendSentiment":"neutral"}],"pageSummary":{"targetsMetThisWeek":1,"totalTargets":1,"streakHighlight":null},"bpDiastolic":{"current":80,"average30":79.5,"range":{"min":60,"max":85}},"profile":{"heightCm":177.8,"age":40,"gender":null,"glucoseUnit":"mg/dL"}}"#)
    case "/api/sync/state":
        sent(#"{"userId":"hermetic-user","timezone":"Europe/Berlin","lastSyncedAt":null,"serverNow":"2026-12-23T08:00:00.000Z","measurements":{"lastUpdatedAt":"2026-12-23T07:00:00.000Z","liveCount":47,"tombstonedCount":0},"medications":{"lastUpdatedAt":"2026-12-22T09:30:00.000Z"},"intakes":{"lastUpdatedAt":"later","liveCount":3}}"#)
    default: nil
    }
}

/// With a list of its own of the doses recorded here, or a flow would know the take of the one before.
func medicationsRepository(_ w: World) -> MedicationsRepository {
    MedicationsRepository(api: w.api, outbox: w.outbox, ownDoseLedger: ResolvedDoseLedger(url: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)))
}

func medicationFlows() async {
    let writes: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("POST", "/api/medications/intake/bulk"):
            sent(#"{"entries":[{"index":0,"status":"inserted","intake":{"id":"intake-9","syncVersion":2},"slotInstant":"2026-12-23T06:00:00.000Z"}]}"#)
        // Before a skip iOS looks whether the dose was taken meanwhile. It was not.
        case ("GET", "/api/medications/intake"): sent(#"[{"id":"intake-1","medicationId":"med-1","scheduledAt":"2026-12-23T06:00:00.000Z","status":"pending","takenAt":null}]"#)
        case ("GET", "/api/medications/med-1/dose-history"):
            sent(#"{"from":"2026-12-22T06:00:00.000Z","to":"2026-12-24T06:00:00.000Z","family":"daily","hasExpectedSlots":true,"rows":[{"kind":"slot","at":"2026-12-23T06:00:00.000Z","timeOfDay":"08:00","status":"upcoming"}]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case ("POST", "/api/medications"), ("PUT", "/api/medications/med-1"): sent(medication)
        case ("POST", _), ("PUT", _): sent(saved)
        default: nil
        }
    }
    await flow("medications.list", answers: reads) { w in
        let repo = medicationsRepository(w)
        for row in try await repo.list() { say(row.id, row.name, row.dose, row.active, row.tracksIntake, row.schedule.entries.count) }
        for row in try await repo.todayIntakes() { say(row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt)) }
        // The world answers the heatmap with today's rows, which is a refusal here as in the app.
        _ = try? await repo.compliance(days: CacheKey.complianceWindowDays)
        let layout = try await repo.listLayout()
        say(layout.version, layout.order.joined(separator: ","), layout.updatedAt ?? "-")
        for row in await (try? repo.complianceSummary()) ?? [] { say(row.medicationId, row.compliance7.rate, row.compliance30.rate) }
    }
    await flow("medications.detail", answers: reads) { w in
        let repo = medicationsRepository(w)
        let id = try await repo.list()[0].id
        let glp1 = try await repo.glp1Details(medicationID: id)
        say(glp1.doseChanges[0].doseValue, glp1.doseChanges[0].doseUnit, wire(glp1.doseChanges[0].effectiveFrom), glp1.recentIntakes.count, glp1.inventory?.pensRemaining ?? 0)
        for row in try await repo.intakeHistory(medicationID: id, limit: 30, offset: 0).events { say(row.id, row.skipped, wire(row.scheduledFor), wire(row.takenAt)) }
        let adherence = try await repo.compliance(medicationID: id)
        say(adherence.isApplicable, adherence.compliance7.rate, adherence.compliance30.rate)
        for row in try await repo.doseHistory(medicationID: id, now: now).rows { say(row.id, row.kind, wire(row.at), row.status?.rawValue ?? "-", wire(row.intake?.takenAt)) }
        let boxes = try await MedicationTherapyLogRepository(api: w.api, outbox: w.outbox).inventoryList(medicationID: id)
        for box in boxes.items { say(box.id, box.state, box.unitsTotal ?? -1, box.unitsRemaining ?? -1, box.containerType?.rawValue ?? "-", wire(box.printedExpiry)) }
        say(boxes.summary?.dosesRemaining ?? -1, boxes.meta.total)
        let courses = try await repo.courses(medicationID: id)
        for course in courses.courses { say(course.id, course.startsOn, course.endsOn ?? "-", wire(course.endedAt), course.status?.rawValue ?? "-") }
        say(courses.canStartCourse)
        _ = try? await repo.medication(id: id)
    }
    await flow("intake.take", answers: writes) { w in
        let repo = medicationsRepository(w)
        _ = try await repo.record(intake: "intake-1", status: .taken, takenAt: slot, injectionSite: .abdomenLeftUpper, idempotencyKey: key)
    }
    await flow("intake.skip", answers: writes) { w in
        _ = try await medicationsRepository(w).record(intake: "intake-1", status: .skipped, takenAt: now, injectionSite: .abdomenLeftUpper, idempotencyKey: key)
    }
    await flow("intake.snooze", answers: writes) { w in
        _ = try await medicationsRepository(w).record(intake: "intake-1", status: .snoozed, takenAt: now, idempotencyKey: key)
    }
    await flow("intake.takeWithoutRow", answers: writes) { w in
        _ = try await medicationsRepository(w).recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: slot, status: .taken, takenAt: slot, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.skipWithoutRow", answers: writes) { w in
        _ = try await medicationsRepository(w).recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: slot, status: .skipped, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.takeEarly", answers: writes) { w in
        let repo = medicationsRepository(w)
        _ = try await repo.recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: now.addingTimeInterval(2 * 3600), status: .taken, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.takeFarAhead", answers: writes) { w in
        let repo = medicationsRepository(w)
        _ = try await repo.recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: now.addingTimeInterval(9 * 3600), status: .taken, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.logFree", answers: writes) { w in
        let repo = medicationsRepository(w)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: slot, takenAt: slot, skipped: false, doseTaken: " 5 mg ", operationID: operation, idempotencyKey: key)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: nil, takenAt: now, skipped: false, extraDose: true, operationID: operation, idempotencyKey: key)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: slot, takenAt: nil, skipped: true, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.correct", answers: writes) { w in
        let repo = medicationsRepository(w)
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(status: "taken", takenAt: slot, skipped: false))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(status: "skipped", skipped: true, takenAtField: .null))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(takenAtField: .value(now)))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(forceSlotInstant: .value(slot)))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(forceSlotInstant: .null))
        try await repo.deleteIntake(medicationId: "med-1", eventId: "intake-1", proof: .seen(SeenIntake(takenAt: slot, skipped: false, syncVersion: 1)))
    }
    await flow("medication.edit", answers: writes) { w in
        let repo = medicationsRepository(w)
        let schedule = MedicationScheduleDTO(windowStart: "08:00", windowEnd: "09:00", label: "morning", dose: "10 mg", timesOfDay: ["08:00"])
        _ = try await repo.create(.init(name: "Lisinopril", dose: "10 mg", active: true, schedules: [schedule], startsOn: "2026-12-23"))
        _ = try await repo.update(id: "med-1", patch: .init(name: "Lisinopril", dose: "20 mg"))
        _ = try await repo.update(id: "med-1", patch: .init(active: false))
        try await repo.archive(id: "med-1")
    }
}

func sayMarks(_ marks: ChartContextMarks?) {
    guard let marks else { return say("no marks") }
    for line in marks.lines { say("line", line.id, wire(line.at)) }
    for area in marks.areas { say("area", area.id, wire(area.range.lowerBound), wire(area.range.upperBound)) }
    for phase in marks.phases { say("phase", phase.id, phase.phase.rawValue, wire(phase.range.lowerBound), wire(phase.range.upperBound)) }
    say("cycle", marks.hasCycle)
    for group in marks.groups(plotWidth: 320, minimumGap: 44) { say("group", group.id, (group.position * 1000).rounded()) }
    for anchor in marks.anchors { say("link", ChartContextWording.link(for: anchor.entry)?.recordID ?? "-", ChartContextWording.day(anchor.entry)) }
}

func bloodPressureFlow() async {
    await flow("bloodPressure.chart", answers: reads) { w in
        let measurements = MeasurementsRepository(api: w.api, outbox: w.outbox)
        let insights = MetricInsightsRepository(api: w.api)
        for point in try await measurements.series(kind: .bloodPressure, days: 30).points { say(point.id, wire(point.at), point.value, point.secondary ?? 0) }
        for row in try await measurements.recent(kind: .bloodPressure, limit: 400) { say(row.kind.rawValue, wire(row.recordedAt), row.value.primaryComponent, row.source.rawValue) }
        let status = try await insights.fetch(metric: .bloodPressure, locale: "en")
        say(status?.text ?? "-", status?.hasProvider ?? false, status?.cached ?? false, wire(status?.updatedAt))
        let summary = try await insights.summary(metric: .bloodPressure)
        say(summary?.count ?? 0, summary?.mean ?? 0, summary?.slope30?.slope ?? 0, summary?.slope30?.direction?.rawValue ?? "-", summary?.avg30LastYear ?? 0)
        let trend = await insights.rangeTrend(metric: .bloodPressure, windowDays: 30)
        say(trend?.trend.rawValue ?? "-", trend?.delta ?? 0, trend?.deltaPct ?? 0, trend?.unit ?? "-")
        for part in try await BloodPressureTimeOfDayRepository(api: w.api).fetch(days: 30).parts { say(part.part.rawValue, part.startHour, part.endHour, part.readingCount, part.systolic ?? 0, part.diastolic ?? 0) }
        for point in try await measurements.bloodPressureDailySeries(part: .morning, from: slot, to: now) ?? [] { say(point.id, wire(point.at), point.value, point.secondary ?? 0) }
        let context = try await ChartContextRepository(api: w.api).fetch()
        for days in [30, 365] { sayMarks(ChartContextLayout.resolve(context, window: now.addingTimeInterval(-Double(days) * 86400) ... now, rangeDays: days, showCycle: true, timeZone: TimeZone(identifier: "Europe/Berlin")!)) }
        let targets = try await InsightsTargetsRepository(api: w.api).fetch()
        for target in targets.targets {
            say(target.type, target.current ?? 0, target.average30 ?? 0, target.trend?.rawValue ?? "-", target.range?.min ?? 0, target.range?.max ?? 0, target.daysInRange7d)
            say(target.consistency7d.map { $0?.rawValue ?? "-" }.joined(separator: ","), target.direction?.direction.rawValue ?? "-", target.direction?.basis.rawValue ?? "-", target.trendSentiment?.rawValue ?? "-")
        }
        say(targets.bpDiastolic?.average30 ?? 0, targets.pageSummary.totalTargets, targets.profile?.heightCm ?? 0)
        say(await (try? measurements.availableKinds())?.map(\.rawValue).sorted().joined(separator: ",") ?? "")
        let line = try? await CoachReadRepository(api: w.api).fetch(metric: CoachReadRepository.metric(for: .bloodPressure)!)
        say("usual range", line != nil)
    }
}

func accountFlows() async {
    await flow("account.profile", answers: reads) { w in
        let settings = SettingsRepository(api: w.api)
        let profile = try await settings.profile()
        say(profile.username ?? "", profile.displayName ?? "", profile.timezone ?? "", profile.heightCm ?? 0)
        let prefs = try await settings.authMeServerPrefs()
        say(prefs.unitPreference ?? "", prefs.glucoseUnit ?? "", prefs.timezone ?? "")
        say(try await w.api.fetchServerVersion().version)
        let state = try await SyncStateRepository(api: w.api).handshake()
        say(state.userId, state.timezone, wire(state.lastSyncedAt), wire(state.serverNow), state.measurements.liveCount, wire(state.medications?.lastUpdatedAt), wire(state.intakes?.lastUpdatedAt), state.intakes?.liveCount ?? -1)
    }
    await flow("account.signOut") { w in try await w.auth.logout() }
}

func signInFlows() async {
    let mfa = ProcessInfo.processInfo.arguments.contains("-uitest-mfa-challenge")
    await flow(mfa ? "signIn.secondFactor" : "signIn.password", signedIn: false) { w in
        switch try await w.auth.login(email: "person@example.org", password: "not-a-password") {
        case .session: break
        case let .mfaRequired(ticket, _):
            _ = try await w.auth.verifyMFA(ticket: ticket, method: .totp, code: "123456", rememberDevice: true)
            _ = try await w.auth.verifyMFA(ticket: ticket, method: .recovery, code: "abcd-efgh")
        }
        say(w.keychain.getString(forKey: KeychainKey.userID) ?? "", w.keychain.getString(forKey: KeychainKey.userDisplayName) ?? "")
    }
    guard !mfa else { return }
    let session = HermeticFixtures.response(forPath: "/api/auth/login", method: "POST").body
    let answer = String(decoding: session, as: UTF8.self)
    await flow("signIn.browser", signedIn: false, answers: { _, path in path == "/api/auth/native/token" ? (200, answer) : nil }) { w in
        _ = await w.auth.registrationStatus()
        _ = await w.auth.oidcStatus()
        _ = await w.auth.webLoginAvailable()
        _ = try await w.auth.webLoginTokenExchange(code: "hlh_code", codeVerifier: "verifier-1")
    }
    await flow("signIn.identityProvider", signedIn: false, answers: { _, path in path == "/api/auth/oidc/native/token" ? (200, answer) : nil }) { w in
        _ = try await w.auth.oidcNativeTokenExchange(code: "hlh_code", codeVerifier: "verifier-1")
    }
    await flow("signIn.register", signedIn: false, answers: { _, path in path == "/api/auth/register" ? (200, answer) : nil }) { w in
        _ = try await w.auth.register(email: "person@example.org", username: "person", password: "not-a-password", inviteToken: "hlv_invite", setupToken: nil)
    }
    await flow("session.refresh", answers: { _, path in path == "/api/auth/refresh" ? (200, answer) : nil }) { w in
        _ = await w.auth.refresh()
    }
}

/// The setup behind the sign-in: what the server says of it, one answer of each page, and the two pages that write into the record.
func setupFlows() async {
    let ledger = #"{"onboarding":{"needs":{"recordTarget":"me","areas":["glucose","sleep"],"units":{"glucoseUnit":"mg/dL","unitPreference":"metric"}}}}"#
    let aboutMe = #"{"aboutMe":null,"conditions":"Hypertension","allergies":null,"coachFocus":null,"pendingQuestions":["Do you smoke?"],"updatedAt":"2026-12-20T08:00:00.000Z","maxChars":4000,"fieldMaxChars":500}"#
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case (_, "/api/setup"):
            sent(#"{"person":{"status":"pending","currentStep":"units","segments":[{"id":"you","screens":[{"id":"who","status":"done"},{"id":"areas","status":"done"},{"id":"units","status":"pending"},{"id":"laterScreen","status":"laterWord"}]},{"id":"sources","screens":[{"id":"sources","status":"pending"}]}],"planned":true,"cardShown":true,"cardDismissed":false,"firstRunOwed":true,"tasks":[{"id":"resume","status":"todo","value":null,"deadline":null,"count":null},{"id":"second-factor","status":"warning","value":null,"deadline":"2026-12-31T22:59:59.000Z","deadlineDate":"2026-12-31","deadlineTimeZone":"Europe/Berlin","count":null},{"status":"todo"},{"id":"source","status":"todo","value":"laterWord","deadline":null,"count":{"done":1,"total":3}}]},"instance":null,"offers":{"relay":"undecided","ai":true}}"#)
        case ("GET", "/api/auth/me"): sent(#"{"id":"hermetic-user",\#(ledger.dropFirst())"#)
        case ("PATCH", "/api/onboarding/answers"): sent(ledger)
        case ("GET", "/api/measurement-categories"):
            sent(#"{"version":2,"categories":[{"id":"body","labelKey":"categories.body","order":1},{"id":"vitals","labelKey":"categories.vitals","order":0}],"assignments":{"WEIGHT":"body","PULSE":"vitals"}}"#)
        case (_, "/api/coach/about-me"): sent(aboutMe)
        case ("GET", "/api/allergies"):
            sent(#"[{"id":"allergy-1","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","severity":"SEVERE","status":"ACTIVE","onsetAt":null,"reaction":"Rash","note":null,"createdAt":"2026-01-01T00:00:00.000Z","updatedAt":"2026-01-01T00:00:00.000Z"}]"#)
        case ("POST", "/api/allergies"):
            sent(#"{"id":"allergy-2","substance":"Pollen","category":"OTHER","type":"ALLERGY","severity":null,"status":"ACTIVE","onsetAt":null,"reaction":null,"note":null,"createdAt":"2026-12-23T08:00:00.000Z","updatedAt":"2026-12-23T08:00:00.000Z"}"#)
        default: nil
        }
    }
    await flow("setup.walk", answers: answers) { w in
        let setup = SetupRepository(api: w.api)
        let state = try await setup.state()
        say(state.person.status.rawValue, state.person.currentStep ?? "-", state.firstRunOwed == true, state.person.planned)
        for screen in state.person.screens { say(screen.id, screen.status.rawValue) }
        for task in state.person.tasks { say(task.id, task.status.rawValue, task.value ?? "-", wire(task.deadline), task.deadlineDate ?? "-", task.count?.total ?? -1) }
        say(state.offers.relay.rawValue, state.offers.ai)
        let known = try await setup.ledger()
        say(known?.needs.recordTarget ?? "-", known?.needs.areas.joined(separator: ",") ?? "-", known?.needs.units.glucoseUnit ?? "-")
        for answer: SetupAnswer in [
            .who(recordTarget: "me"), .areas(["glucose", "sleep"]), .units(unitPreference: "metric", glucoseUnit: "mg/dL", timezone: "Europe/Berlin"),
            .units(unitPreference: "metric", glucoseUnit: nil, timezone: "Europe/Berlin"), .skipped(step: "sources"), .reminders, .ai, .confirm(managedRecordId: nil)
        ] { _ = try await setup.answer(answer) }
        _ = try await setup.setCardDismissed(true)
        let map = await MeasurementCategoriesRepository(api: w.api).categoryMap()
        say(map.orderedCategories.map(\.id).joined(separator: ","), map.categoryId(forRawType: "WEIGHT") ?? "-")
    }
    await flow("setup.anamnesis", answers: answers) { w in
        let about = CoachAboutMeRepository(api: w.api)
        let stored = try await about.get()
        say(stored.conditions ?? "-", stored.coachFocus ?? "-", stored.pendingQuestions.count, stored.maxChars, stored.fieldMaxChars)
        let base = CoachAboutMeWrite(aboutMe: "", conditions: "Hypertension", allergies: "", coachFocus: "")
        let draft = CoachAboutMeWrite(aboutMe: "", conditions: "Hypertension", allergies: "", coachFocus: "Sleep better")
        _ = try await about.save(changes: CoachAboutMeFieldChanges(from: base, to: draft))
        let allergies = AllergiesRepository(api: w.api, outbox: w.outbox)
        for row in try await allergies.list(includeInactive: true) { say(row.id, row.substance, row.severity?.rawValue ?? "-", row.status.rawValue) }
        say(try await allergies.create(AllergyCreate(substance: "Pollen")).id)
    }
}

UserDefaults.standard.set("en", forKey: "hl.settings.language")
if ProcessInfo.processInfo.arguments.contains("--world") {
    try FixtureWorld.write(to: ProcessInfo.processInfo.arguments[1])
    exit(0)
}
if ProcessInfo.processInfo.arguments.contains("-uitest-auth-journey") { await signInFlows() } else {
    await medicationFlows()
    await bloodPressureFlow()
    await accountFlows()
    await healthRecordFlows()
    await wellbeingFlows()
    await setupFlows()
    await settingsFlows()
    await storeFlows()
    await bodyDataFlows()
    await vaultFlows()
    await server151Flows()
}
for flow in flows {
    let data = try JSONSerialization.data(withJSONObject: flow, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    try (data + Data("\n".utf8)).write(to: URL(fileURLWithPath: ProcessInfo.processInfo.arguments[1]).appendingPathComponent("\(flow["flow"]!).json"))
}
