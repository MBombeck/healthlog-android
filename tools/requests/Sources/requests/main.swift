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
}

var flows: [[String: Any]] = []
let sent = { (json: String) in (200, #"{"data":\#(json),"error":null}"#) }
let saved = #"{"id":"intake-1","medicationId":"med-1","scheduledFor":"2026-12-23T06:00:00.000Z","takenAt":"2026-12-23T06:00:00.000Z","status":"taken","skipped":false,"syncVersion":3,"slotInstant":"2026-12-23T06:00:00.000Z"}"#
let medication = #"{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"notificationsEnabled":true,"schedules":[]}"#

/// What the iOS code made of the answers, one line per thing.
nonisolated(unsafe) var said: [String] = []
func say(_ values: Any...) { said.append(values.map { "\($0)" }.joined(separator: "|")) }
func wire(_ date: Date?) -> String { date.map { ISO8601DateFormatter().string(from: $0) } ?? "-" }

func flow(_ name: String, signedIn: Bool = true, answers: @escaping (String, String) -> (Int, String)? = { _, _ in nil }, _ run: (World) async throws -> Void) async {
    Recorder.exchanges = []
    said = []
    Recorder.answers = answers
    var failure: String?
    do {
        let world = try World(signedIn: signedIn)
        do { try await run(world) } catch { failure = "\(error)" }
        await world.auth.revokeTask?.value
    } catch { failure = "setup \(error)" }
    try? await Task.sleep(for: .milliseconds(50))
    if let failure { FileHandle.standardError.write(Data("\(name): \(failure)\n".utf8)) }
    let exchanges = Recorder.exchanges.map { e -> [String: Any] in
        ["method": e.method, "path": e.path, "query": e.query, "headers": e.headers, "body": e.body, "status": e.status, "response": e.response]
    }
    flows.append(["flow": name, "exchanges": exchanges, "said": said])
}

func medicationFlows() async {
    let writes: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("POST", "/api/medications/intake/bulk"):
            sent(#"{"entries":[{"index":0,"status":"inserted","intake":{"id":"intake-9","syncVersion":2},"slotInstant":"2026-12-23T06:00:00.000Z"}]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case ("POST", "/api/medications"), ("PUT", "/api/medications/med-1"): sent(medication)
        case ("POST", _), ("PUT", _): sent(saved)
        default: nil
        }
    }
    await flow("medications.list") { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.list() { say(row.id, row.name, row.dose, row.active, row.tracksIntake, row.schedule.entries.count) }
        for row in try await repo.todayIntakes() { say(row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt)) }
        // The world answers the heatmap with today's rows, which is a refusal here as in the app.
        _ = try? await repo.compliance(days: CacheKey.complianceWindowDays)
        _ = try? await repo.listLayout()
        for row in await (try? repo.complianceSummary()) ?? [] { say(row.medicationId, row.compliance7.rate, row.compliance30.rate) }
    }
    await flow("medications.detail") { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        let id = try await repo.list()[0].id
        _ = try? await repo.glp1Details(medicationID: id)
        for row in try await repo.intakeHistory(medicationID: id, limit: 30, offset: 0).events { say(row.id, row.skipped, wire(row.scheduledFor), wire(row.takenAt)) }
        let adherence = try await repo.compliance(medicationID: id)
        say(adherence.isApplicable, adherence.compliance7.rate, adherence.compliance30.rate)
        _ = try? await repo.doseHistory(medicationID: id, now: now)
        _ = try? await MedicationTherapyLogRepository(api: w.api, outbox: w.outbox).inventoryList(medicationID: id)
        _ = try? await repo.courses(medicationID: id)
        _ = try? await repo.medication(id: id)
    }
    await flow("intake.take", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        _ = try await repo.record(intake: "intake-1", status: .taken, takenAt: slot, injectionSite: .abdomenLeftUpper, idempotencyKey: key)
    }
    await flow("intake.skip", answers: writes) { w in
        _ = try await MedicationsRepository(api: w.api, outbox: w.outbox).record(intake: "intake-1", status: .skipped, takenAt: now, injectionSite: .abdomenLeftUpper, idempotencyKey: key)
    }
    await flow("intake.snooze", answers: writes) { w in
        _ = try await MedicationsRepository(api: w.api, outbox: w.outbox).record(intake: "intake-1", status: .snoozed, takenAt: now, idempotencyKey: key)
    }
    await flow("intake.takeWithoutRow", answers: writes) { w in
        _ = try await MedicationsRepository(api: w.api, outbox: w.outbox).recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: slot, status: .taken, takenAt: slot, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.skipWithoutRow", answers: writes) { w in
        _ = try await MedicationsRepository(api: w.api, outbox: w.outbox).recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: slot, status: .skipped, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.takeEarly", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        _ = try await repo.recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: now.addingTimeInterval(2 * 3600), status: .taken, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.takeFarAhead", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        _ = try await repo.recordFromReminderReturningReceipt(medicationId: "med-1", scheduledFor: now.addingTimeInterval(9 * 3600), status: .taken, takenAt: now, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.logFree", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: slot, takenAt: slot, skipped: false, doseTaken: " 5 mg ", operationID: operation, idempotencyKey: key)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: nil, takenAt: now, skipped: false, extraDose: true, operationID: operation, idempotencyKey: key)
        _ = try await repo.logIntakeReturningSlot(medicationId: "med-1", scheduledFor: slot, takenAt: nil, skipped: true, operationID: operation, idempotencyKey: key)
    }
    await flow("intake.correct", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(status: "taken", takenAt: slot, skipped: false))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(status: "skipped", skipped: true, takenAtField: .null))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(takenAtField: .value(now)))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(forceSlotInstant: .value(slot)))
        _ = try await repo.updateIntake(medicationId: "med-1", eventId: "intake-1", patch: .init(forceSlotInstant: .null))
        try await repo.deleteIntake(medicationId: "med-1", eventId: "intake-1")
    }
    await flow("medication.edit", answers: writes) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        let schedule = MedicationScheduleDTO(windowStart: "08:00", windowEnd: "09:00", label: "morning", dose: "10 mg", timesOfDay: ["08:00"])
        _ = try await repo.create(.init(name: "Lisinopril", dose: "10 mg", active: true, schedules: [schedule], startsOn: "2026-12-23"))
        _ = try await repo.update(id: "med-1", patch: .init(name: "Lisinopril", dose: "20 mg"))
        _ = try await repo.update(id: "med-1", patch: .init(active: false))
        try await repo.delete(id: "med-1")
    }
}

func bloodPressureFlow() async {
    await flow("bloodPressure.chart") { w in
        let measurements = MeasurementsRepository(api: w.api, outbox: w.outbox)
        let insights = MetricInsightsRepository(api: w.api)
        for point in try await measurements.series(kind: .bloodPressure, days: 30).points { say(point.id, wire(point.at), point.value, point.secondary ?? 0) }
        for row in try await measurements.recent(kind: .bloodPressure, limit: 400) { say(row.kind.rawValue, wire(row.recordedAt), row.value.primaryComponent, row.source.rawValue) }
        _ = try? await insights.fetch(metric: .bloodPressure, locale: "en")
        _ = try? await insights.summary(metric: .bloodPressure)
        _ = await insights.rangeTrend(metric: .bloodPressure, windowDays: 30)
        for part in try await BloodPressureTimeOfDayRepository(api: w.api).fetch(days: 30).parts { say(part.part.rawValue, part.startHour, part.endHour, part.readingCount, part.systolic ?? 0, part.diastolic ?? 0) }
        _ = try? await measurements.bloodPressureDailySeries(part: .morning, from: slot, to: now)
        _ = try? await ChartContextRepository(api: w.api).fetch()
        _ = try? await InsightsTargetsRepository(api: w.api).fetch()
        say(await (try? measurements.availableKinds())?.map(\.rawValue).sorted().joined(separator: ",") ?? "")
    }
}

func accountFlows() async {
    await flow("account.profile") { w in
        let settings = SettingsRepository(api: w.api)
        let profile = try await settings.profile()
        say(profile.username ?? "", profile.displayName ?? "", profile.timezone ?? "", profile.heightCm ?? 0)
        let prefs = try await settings.authMeServerPrefs()
        say(prefs.unitPreference ?? "", prefs.glucoseUnit ?? "", prefs.timezone ?? "")
        say(try await w.api.fetchServerVersion().version)
        _ = try? await SyncStateRepository(api: w.api).handshake()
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

UserDefaults.standard.set("en", forKey: "hl.settings.language")
if ProcessInfo.processInfo.arguments.contains("-uitest-auth-journey") { await signInFlows() } else {
    await medicationFlows()
    await bloodPressureFlow()
    await accountFlows()
}
for flow in flows {
    let data = try JSONSerialization.data(withJSONObject: flow, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    try (data + Data("\n".utf8)).write(to: URL(fileURLWithPath: ProcessInfo.processInfo.arguments[1]).appendingPathComponent("\(flow["flow"]!).json"))
}
