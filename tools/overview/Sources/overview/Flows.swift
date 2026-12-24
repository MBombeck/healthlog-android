import Foundation
@testable import HealthLogCore

// The moment every flow runs at, on both platforms.
let started = Date()
let key = IdempotencyKey(raw: "00000000-0000-4000-8000-000000000001")
let features = ["daily.asks", "daily.morning", "daily.scores-short-labels", "sleep.night-rating", "dashboard.hero-rings"].joined(separator: "\n")

final class World {
    let api: APIClient
    let outbox: OutboxQueue
    let keychain = MemoryKeychain()
    init() throws {
        for (name, value) in [
            (KeychainKey.serverURL, "https://uitest.hermetic.local"), (KeychainKey.deviceID, "device-1"), (KeychainKey.authToken, "bearer-1"),
            (KeychainKey.refreshToken, "refresh-1"), (KeychainKey.userID, "hermetic-user"),
        ] { try keychain.setString(value, forKey: name) }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Recorder.self]
        let environment = AppEnvironment(baseURL: URL(string: "https://uitest.hermetic.local"), bundleID: "dev.healthlog.app", appVersion: "1.7.0", buildNumber: "1")
        api = APIClient(environment: environment, keychain: keychain, sessionConfiguration: configuration)
        let keychain = keychain
        outbox = try OutboxQueue(inMemory: true, currentOwnerProvider: { keychain.getString(forKey: KeychainKey.userID) }, currentAuthTokenProvider: { keychain.getString(forKey: KeychainKey.authToken) })
    }
}

/// `answers.json`: by method and path, with the name of the flow before it where two flows want another answer.
nonisolated(unsafe) var answers: [String: Any] = [:]
nonisolated(unsafe) var told: [[String: Any]] = []
nonisolated(unsafe) var flows: [[String: Any]] = []

/// What the iOS code made of an answer.
func say(_ name: String, _ value: Any?) {
    var lines: [String: String] = [:]
    if let value { tell(value, "", into: &lines) } else { lines[""] = "nil" }
    told.append(["name": name, "told": lines])
}

/// Says the value, or that it failed.
func said<T>(_ name: String, _ body: () async throws -> T?) async {
    do { say(name, try await body()) } catch { say(name, "failed"); FileHandle.standardError.write(Data("\(name): \(error)\n".utf8)) }
}

func flow(_ name: String, _ run: (World) async throws -> Void) async throws {
    Recorder.exchanges = []
    told = []
    Recorder.answers = { method, path in
        guard let answer = answers["\(name) \(method) \(path)"] ?? answers["\(method) \(path)"] else {
            FileHandle.standardError.write(Data("\(name): no answer for \(method) \(path)\n".utf8))
            return (599, "")
        }
        if let text = answer as? String { return (200, text) }
        if let refusal = answer as? [String: Any], let status = refusal["status"] as? Int, let body = refusal["body"] {
            return (status, String(decoding: try! JSONSerialization.data(withJSONObject: body), as: UTF8.self))
        }
        return (200, String(decoding: try! JSONSerialization.data(withJSONObject: ["data": answer, "error": NSNull()], options: .fragmentsAllowed), as: UTF8.self))
    }
    let world = try World()
    await world.outbox.useCipher(OutboxPayloadCipher(keychain: world.keychain))
    // What came before a failure is written all the same.
    do { try await run(world) } catch { FileHandle.standardError.write(Data("\(name): \(error)\n".utf8)) }
    let exchanges = Recorder.exchanges.map { e -> [String: Any] in
        ["method": e.method, "path": e.path, "query": e.query, "headers": e.headers, "body": e.body, "status": e.status, "response": e.response]
    }
    flows.append(["flow": name, "moment": moment(started), "exchanges": exchanges, "said": [String](), "told": told])
}

func homeFlows() async throws {
    try await flow("home.digest") { w in
        let repo = DailyDigestRepository(api: w.api, featureKeys: { features })
        await said("digest") { try await repo.fetch() }
        await said("morning") { try await repo.fetchMorning() }
        await said("dismiss") { try await repo.dismiss(itemKey: "illness:episode-1"); return "done" }
        await said("keep") { try await repo.coachCheckinKeep(planId: "plan-1"); return "done" }
        await said("letGo") { try await repo.coachCheckinLetGo(planId: "plan-1"); return "done" }
    }
    try await flow("home.dashboard") { w in
        let repo = DashboardRepository(api: w.api, heroItemKindsDeclared: { true }, featureKeys: { features })
        await said("summary") { try await repo.summary() }
        await said("snapshot") { try await repo.snapshotBriefing() }
        await said("layout") { try await repo.widgetLayout() }
        let layout = try await repo.widgetLayout()
        await said("saved") { try await repo.setWidgetLayout(layout) }
        await said("reset") { try await repo.resetWidgetLayout(); return "done" }
        await said("token") { await repo.currentWidgetLayoutToken() }
    }
    try await flow("home.healthScore") { w in
        let repo = AnalyticsRepository(api: w.api)
        await said("score") { try await repo.healthScore() }
        await said("pillars") { try await repo.healthScorePillars() }
        await said("history") { try await repo.healthScoreHistory(days: 30) }
        let config = HealthScoreConfigRepository(api: w.api)
        await said("config") { try await config.fetch() }
        await said("chosen") { try await config.update(pillars: [.bloodPressure, .sleep, .activity]) }
    }
    try await flow("home.hints") { w in
        let repo = DismissedHintsRepository(api: w.api)
        await said("list") { try await repo.list() }
        await said("change") { try await repo.change(dismiss: ["home.widgets"], restore: ["labs.scan"]) }
    }
}

func insightsFlows() async throws {
    try await flow("insights.overview") { w in
        let repo = InsightsRepository(api: w.api)
        await said("cards") { try await repo.cards() }
        await said("comprehensive") { try await repo.comprehensive() }
        await said("correlations") { try await repo.correlations() }
        await said("feedback") { try await repo.submitFeedback(recommendationId: "rec-1", helpful: true, freeText: "Thanks"); return "done" }
        await said("read") { try await repo.readBriefing() }
        await said("generated") { try await repo.generateBriefing(force: true) }
    }
    try await flow("insights.layout") { w in
        let repo = InsightsLayoutRepository(api: w.api, outbox: w.outbox)
        await said("layout") { try await repo.fetch() }
        let layout = try await repo.fetch()
        await said("saved") { try await repo.update(layout.togglingVisibility(forId: "WEIGHT"), idempotencyKey: key) }
        await said("reset") { try await repo.reset() }
    }
    try await flow("insights.derived") { w in
        let repo = DerivedMetricsRepository(api: w.api)
        await said("single") { try await repo.fetch(metric: "READINESS") }
        await said("batch") { await repo.fetchBatch(["READINESS", "SLEEP_SCORE"]) }
        await said("sameTime") { try await repo.fetchSameTimeBaseline() }
        await said("detail") { try await repo.fetchDetail(metric: "SLEEP_SCORE", day: "2026-12-20") }
        await said("history") { try await repo.scoreHistory(score: "SLEEP_SCORE", days: 30) }
    }
    try await flow("insights.signals") { w in
        let repo = ClinicalSignalsRepository(api: w.api)
        await said("health") { await repo.fetchHealthStatus() }
        await said("breathing") { await repo.fetchBreathingScreening() }
        await said("labs") { await repo.fetchLabsChanges() }
        await said("correlations") { try await CorrelationsDiscoveryRepository(api: w.api).fetch() }
        let patterns = PatternsRepository(api: w.api)
        await said("patterns") { try await patterns.fetch() }
        await said("dismissed") { try await patterns.setDismissed(true, patternId: "pattern-1") }
    }
    try await flow("insights.reads") { w in
        let ecg = EcgRepository(api: w.api)
        await said("ecg") { try await ecg.fetchList() }
        await said("ecgDetail") { try await ecg.fetchDetail(id: "ecg-1") }
        await said("rhythm") { try await RhythmEventsRepository(api: w.api).fetch() }
        await said("recovery") { try await RecoveryInsightsRepository(api: w.api).fetch() }
        await said("narrative") { try await NarrativeRepository(api: w.api).fetch(period: .week, locale: "de") }
        await said("pulseDay") { try await IntradayPulseRepository(api: w.api).fetch(dateKey: "2026-12-20", todayKey: "2026-12-23") }
        await said("vitalDay") { try await IntradayVitalRepository(api: w.api).fetch(kind: .spo2, dateKey: nil, todayKey: "2026-12-23") }
    }
    try await flow("insights.sleep") { w in
        let repo = SleepNightRepository(api: w.api)
        await said("night") { try await repo.night(forDayKey: "2026-12-22") }
        await said("rate") { try await repo.rate(dayKey: "2026-12-22", rating: .good) }
        let insights = SleepInsightsRepository(api: w.api)
        await said("rhythm") { try await insights.rhythm() }
        await said("stages") { try await insights.stageBreakdown() }
    }
    try await flow("timeline") { w in
        let repo = TimelineRepository(api: w.api)
        await said("timeline") { try await repo.fetchTimeline(zoom: .quarter, from: "2026-10-01", to: "2026-12-23", values: ["WEIGHT", "RESTING_HEART_RATE"]) }
        await said("labs") { try await repo.fetchLabs(from: "2026-10-01", to: "2026-12-23", markerKey: "marker:ldl") }
    }
}

func coachFlows() async throws {
    try await flow("coach.aboutMe") { w in
        let repo = CoachAboutMeRepository(api: w.api, outbox: w.outbox)
        await said("read") { try await repo.get() }
        await said("saved") { try await repo.save(changes: CoachAboutMeFieldChanges(
            from: CoachAboutMeWrite(aboutMe: "Runner", conditions: "", allergies: "", coachFocus: ""),
            to: CoachAboutMeWrite(aboutMe: "Runner", conditions: "", allergies: "Pollen", coachFocus: "Sleep")
        )) }
        await said("updated") { try await repo.update(CoachAboutMeWrite(aboutMe: "Runner", conditions: "", allergies: "Pollen", coachFocus: "Sleep")) }
        await said("adopted") { try await repo.adopt(CoachAboutMeAdoptWrite(question: "Do you smoke?", answer: "No"), idempotencyKey: key) }
        await said("remembered") { try await repo.adopt(CoachAboutMeAdoptWrite(question: nil, answer: "I work at night"), idempotencyKey: key) }
        await said("dismissed") { try await repo.dismissQuestion(CoachAboutMeDismissWrite(question: "Do you smoke?"), idempotencyKey: key) }
    }
    try await flow("coach.history") { w in
        let repo = CoachConversationHistoryRepository(api: w.api)
        await said("list") { try await repo.list() }
        await said("more") { try await repo.list(cursor: "cursor-1", limit: 20) }
        await said("detail") { try await repo.detail(id: "conversation-1") }
        await said("delete") { try await repo.deleteConversation(id: "conversation-1"); return "done" }
        let facts = CoachFactsRepository(api: w.api)
        await said("facts") { try await facts.list() }
        await said("forget") { try await facts.forget(id: "fact-1") }
        await said("forgetAll") { try await facts.forgetAll() }
        await said("accept") { try await CoachCadenceSuggestionsRepository(api: w.api).act(cadenceId: "weight-weekly", action: .accept); return "done" }
        let service = CoachServerService(api: w.api)
        await said("nudge") { try await service.nudgeStatus() }
        await said("seen") { try await service.markCoachSeen(); return "done" }
    }
    try await flow("coach.turn") { w in
        let service = CoachServerService(api: w.api)
        await said("first") { try await service.respond(
            message: "How did I sleep?", conversationId: nil, locale: "de",
            scope: CoachScopeWire(sources: ["sleep", "hrv"], window: "last30days"), prefill: "How did I sleep?"
        ) }
        await said("second") { try await service.respond(
            message: "Yes", conversationId: "conversation-1", locale: "de",
            decision: .plan(.init(messageId: "message-1", planId: "plan-1", accept: true))
        ) }
        await said("third") { try await service.respond(
            message: "No", conversationId: "conversation-1", locale: "en",
            decision: .memory(.init(messageId: "message-1", proposalId: "proposal-1", accept: false))
        ) }
    }
    try await flow("coach.consent") { w in
        let repo = ConsentReceiptRepository(api: w.api)
        await said("active") { try await repo.hasActiveFullConsentReceipt() }
        await said("minted") { try await repo.mintFullConsentReceipt(artefact: "{}", signedAt: started); return "done" }
        await said("recorded") { await repo.recordAcceptedConsent(artefact: "{}", checkExisting: true) }
        await said("revoked") { await repo.revokeAll(); return "done" }
    }
}

func recordFlows() async throws {
    try await flow("sharing") { w in
        let repo = ShareLinkRepository(api: w.api)
        await said("links") { try await repo.list() }
        await said("created") { try await repo.create(CreateShareLinkBody(
            label: "Practice", rangeStart: "2026-09-24", rangeEnd: nil, expiresAt: "2027-01-22T00:00:00.000Z",
            selection: ReportSelection(leaves: ["WEIGHT", "MEDICATIONS"])
        ), elevation: "proof-1") }
        await said("revoked") { try await repo.revoke(id: "link-1"); return "done" }
        let profiles = ReportSelectionRepository(api: w.api)
        await said("profile") { try await profiles.fetch() }
        await said("replaced") { try await profiles.replace(SavedReportProfile(
            selection: ReportSelection(leaves: ["WEIGHT", "MEDICATIONS"]), format: .fhir, rangeDays: 180, includeCharts: false
        )) }
        await said("capabilities") { try await ServerCapabilitiesRepository(api: w.api).fetch() }
        await said("report") { try await DoctorReportService(api: w.api).downloadPDF(
            days: 90, locale: "de", selection: ReportSelection(leaves: ["WEIGHT"]), practiceName: "Practice"
        ).count }
    }
    try await flow("records") { w in
        let repo = PersonalRecordsRepository(api: w.api)
        await said("all") { try await repo.list() }
        await said("weight") { try await repo.list(metricType: "WEIGHT", limit: 20) }
        await said("achievements") { try await AchievementsRepository(api: w.api).list() }
    }
}
