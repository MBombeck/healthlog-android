// Runs the stores of iOS over the same requests and keeps what a page would show after each step.
import Foundation
@testable import HealthLogCore

/// The moment of this run. Kotlin holds its clock at it.
let moment = Date(timeIntervalSince1970: Date().timeIntervalSince1970.rounded(.down))
let berlin = TimeZone(identifier: "Europe/Berlin")!

private struct Online: ReachabilityProviding {
    var isOnlineStream: AsyncStream<Bool> { AsyncStream { $0.yield(true) } }
    func isCurrentlyOnline() async -> Bool { true }
}

/// A local time of the day of this run.
private func at(_ hour: Int) -> Date {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = berlin
    return calendar.date(bySettingHour: hour, minute: 0, second: 0, of: moment)!
}

/// The same as the server writes it.
private func today(_ hour: Int) -> String {
    let formatter = ISO8601DateFormatter()
    formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    return formatter.string(from: at(hour))
}

private let medications = """
[{"id":"med-1","name":"Lisinopril","dose":"10 mg","active":true,"notificationsEnabled":true,"schedules":[{"windowStart":"08:00","windowEnd":"09:00","timesOfDay":["08:00","20:00"]}]},
{"id":"med-2","name":"Naproxen","dose":"250 mg","active":true,"notificationsEnabled":true,"schedules":[{"windowStart":"12:00","timesOfDay":["12:00"]}]},
{"id":"med-3","name":"Vitamin D","dose":"1000 IU","active":true,"notificationsEnabled":false,"schedules":[{"windowStart":"18:00","timesOfDay":["18:00"]}]},
{"id":"med-4","name":"Ibuprofen","dose":"400 mg","active":false,"notificationsEnabled":false,"schedules":[]},
{"id":"med-5","name":"Insulin","dose":"8 IU","active":true,"trackIntake":false,"schedules":[]}]
"""

/// One dose is taken and three are open, one of them without a row of the server.
private let rows = """
[{"id":"intake-1","medicationId":"med-1","scheduledAt":"\(today(8))","status":"taken","takenAt":"\(today(8))"},
{"id":"intake-2","medicationId":"med-1","scheduledAt":"\(today(20))","status":"pending","takenAt":null},
{"id":"intake-3","medicationId":"med-2","scheduledAt":"\(today(12))","status":"pending","takenAt":null}]
"""

private func world(refusing: (Int, String)? = nil) -> (String, String) -> (Int, String)? {
    { method, path in
        if method != "GET", let refusing { return refusing }
        return switch (method, path) {
        case ("GET", "/api/medications"): sent(medications)
        case ("GET", "/api/medications/intake"): sent(rows)
        case ("GET", "/api/medications/layout"): sent(#"{"version":1,"order":["med-2","med-1"]}"#)
        case ("GET", "/api/medications/compliance"): sent(#"{"medications":[]}"#)
        case ("POST", "/api/medications/intake"):
            sent(#"{"id":"intake-3","medicationId":"med-2","scheduledFor":"\#(today(12))","takenAt":"\#(today(12))","skipped":false,"syncVersion":4}"#)
        case ("POST", "/api/medications/intake/bulk"):
            sent(#"{"entries":[{"index":0,"status":"inserted","intake":{"id":"intake-9","syncVersion":2},"slotInstant":"\#(today(18))"}]}"#)
        case ("PUT", "/api/medications/med-1/intake/intake-1"):
            sent(#"{"id":"intake-1","medicationId":"med-1","scheduledFor":"\#(today(8))","takenAt":"\#(today(9))","skipped":false,"syncVersion":5,"slotInstant":"\#(today(8))"}"#)
        case ("POST", "/api/medications/med-2/intake"):
            sent(#"{"id":"intake-8","medicationId":"med-2","scheduledFor":"\#(today(12))","takenAt":"\#(today(10))","skipped":false,"syncVersion":1,"slotInstant":"\#(today(12))"}"#)
        case ("GET", "/api/medications/med-2/dose-history"):
            sent(#"{"from":"\#(today(0))","to":"\#(today(23))","family":"daily","hasExpectedSlots":true,"rows":[{"kind":"slot","at":"\#(today(12))","timeOfDay":"12:00","status":"upcoming"}]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case ("POST", "/api/medications"): sent(#"{"id":"med-6","name":"Magnesium","dose":"300 mg","active":true,"schedules":[]}"#)
        case ("PUT", "/api/medications/med-1"): sent(#"{"id":"med-1","name":"Lisinopril","dose":"20 mg","active":true,"schedules":[]}"#)
        default: nil
        }
    }
}

private func word(_ error: HLError?) -> String {
    switch error {
    case nil: "-"
    case let .server(status, code, _): "server \(status) \(code ?? "-")"
    case .network: "network"
    case .decoding: "decoding"
    default: "other"
    }
}

private func word(_ outcome: MedicationsStore.WriteOutcome) -> String {
    switch outcome {
    case .success: "success"
    case .queued: "queued"
    case let .failed(error): "failed, \(word(error))"
    }
}

@MainActor private func makeStore(_ w: World) throws -> (MedicationsStore, UndoCoordinator) {
    let swr = SWRCoordinator(cache: SWRCache(modelContainer: try SWRCache.makeInMemory()), reachability: Online())
    let undo = UndoCoordinator()
    let ledger = ResolvedDoseLedger(url: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString))
    let store = MedicationsStore(repo: MedicationsRepository(api: w.api, outbox: w.outbox, swr: swr, ownDoseLedger: ledger), swr: swr, undoCoordinator: undo)
    store.resolvedDoseLedger = ledger
    store.profileTimeZoneProvider = { berlin }
    return (store, undo)
}

/// Lets the requests a step has started end first, so no next step finds them under way. Some of them nobody waits for in the app either.
@MainActor private func sayToday(_ store: MedicationsStore, after step: String) async {
    try? await Task.sleep(for: .milliseconds(200))
    await store.awaitAuthenticatedSessionQuiescence()
    say("after", step, word(store.error))
    for row in store.derivedTodayIntakes { say("  dose", row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt)) }
    switch store.todayState {
    case .unknown: say("  unknown")
    case let .unconfirmed(scheduled): say("  unconfirmed", scheduled)
    case let .confirmed(count): say("  today", count.scheduled, count.taken, count.open, count.openMedicationIds.sorted().joined(separator: ","))
    }
}

@MainActor private func sayList(_ store: MedicationsStore, after step: String) {
    say("after", step, word(store.error))
    say("  active", store.activeMedications.map { "\($0.name) \($0.dose)" }.joined(separator: ", "))
    say("  archived", store.archivedMedications.map(\.name).joined(separator: ", "))
}

@MainActor private func doses() async {
    await flow("store.doses", answers: world()) { w in
        let (store, undo) = try makeStore(w)
        await store.load()
        await store.awaitAuthenticatedSessionQuiescence()
        sayList(store, after: "load")
        await sayToday(store, after: "load")
        say(word(await store.markIntakeQuickUndoable(intakeId: "intake-3", status: .taken, now: moment)))
        await sayToday(store, after: "taken")
        await undo.performUndo()
        await sayToday(store, after: "undone")
        say(word(await store.markIntakeQuickUndoable(intakeId: "intake-3", status: .skipped, now: moment)))
        await sayToday(store, after: "skipped")
        let without = store.derivedTodayIntakes.first { $0.medicationId == "med-3" }!.id
        say(word(await store.markIntakeQuickUndoable(intakeId: without, status: .taken, now: moment)))
        await sayToday(store, after: "taken without a row")
        await undo.performUndo()
        await sayToday(store, after: "undone without a row")
        await store.load(force: true)
        await sayToday(store, after: "read again")
    }
    for (name, answer) in [("store.refused", (422, #"{"data":null,"error":"No such dose","meta":{"errorCode":"medications.intake.invalid"}}"#)), ("store.unreachable", (503, ""))] {
        await flow(name, answers: world(refusing: answer)) { w in
            let (store, undo) = try makeStore(w)
            await store.load()
            await store.awaitAuthenticatedSessionQuiescence()
            say(word(await store.markIntakeQuickUndoable(intakeId: "intake-3", status: .taken, now: moment)))
            await sayToday(store, after: "taken")
            say("undo", undo.current != nil, "waiting", await w.outbox.snapshot.map(\.kind.rawValue).joined(separator: ","))
            say(word(await store.update(id: "med-1", patch: .init(dose: "20 mg"))))
            sayList(store, after: "changed")
            say(word(await store.archive(id: "med-2", now: moment)))
            sayList(store, after: "archived")
            say("waiting", await w.outbox.snapshot.map(\.kind.rawValue).joined(separator: ","))
        }
    }
    await flow("store.list", answers: world()) { w in
        let (store, _) = try makeStore(w)
        await store.load()
        await store.awaitAuthenticatedSessionQuiescence()
        say(word(await store.create(.init(name: "Magnesium", dose: "300 mg"))))
        sayList(store, after: "added")
        say(word(await store.update(id: "med-1", patch: .init(dose: "20 mg"))))
        sayList(store, after: "changed")
        say(word(await store.archive(id: "med-1", now: moment)))
        sayList(store, after: "archived")
        store.clearOnLogout()
        sayList(store, after: "signed out")
        await sayToday(store, after: "signed out")
    }
}

@MainActor private func corrections() async {
    await flow("store.corrections", answers: world()) { w in
        let (store, _) = try makeStore(w)
        await store.load()
        await sayToday(store, after: "load")
        say(word(await store.editIntakeTakenAt(medicationId: "med-1", eventId: "intake-1", takenAt: at(9), now: moment)))
        await sayToday(store, after: "another time")
        say(word(await store.editIntakeTakenAt(medicationId: "med-1", eventId: "intake-1", takenAt: moment.addingTimeInterval(2 * 86400), now: moment)))
        await sayToday(store, after: "a time to come")
        say(word(await store.markIntakeRetroactively(medicationId: "med-1", eventId: "intake-1", status: .skipped, scheduledAt: at(8), now: moment)))
        await sayToday(store, after: "skipped after all")
        say(word(await store.pinIntakeToSlot(medicationId: "med-1", eventId: "intake-1", slotInstant: at(20))))
        say(word(await store.unpinIntake(medicationId: "med-1", eventId: "intake-1")))
        await sayToday(store, after: "pinned and unpinned")
        say(word(await store.deleteIntake(medicationId: "med-1", eventId: "intake-1")))
        await sayToday(store, after: "deleted")
        say(word(await store.logIntakeFree(medicationId: "med-2", takenAt: at(10), skipped: false, doseTaken: "500 mg")))
        await sayToday(store, after: "entered by hand")
        say("slots", await store.daySlots(medicationId: "med-2", day: moment)?.count ?? -1)
        say(word(await store.endMedication(id: "med-2", on: moment)))
        say(word(await store.pauseMedication(id: "med-1")))
        say(word(await store.reactivateMedication(id: "med-1")))
        sayList(store, after: "ended, paused and taken up")
    }
}

@MainActor private func detail() async {
    // First with the history of the server, then without it, from the doses and the plan.
    for (name, answers) in [("store.detail", reads), ("store.detailOlderServer", { _, _ in nil })] as [(String, (String, String) -> (Int, String)?)] {
        await flow(name, answers: answers) { w in
            let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
            let medication = try await repo.list()[0]
            let store = MedicationDetailStore(
                medication: medication, repo: repo, therapyRepo: MedicationTherapyLogRepository(api: w.api, outbox: w.outbox), profileTimeZoneProvider: { berlin }
            )
            await store.load()
            say(word(store.error), store.isLoading, store.intakes.count, store.hasMoreIntakes, store.hasSettledComplianceLoad)
            switch store.complianceKPIState() {
            case .pending: say("pending")
            case let .server(a): say("server", a.rate, a.taken, a.expected, a.windowDays ?? -1, a.missed ?? -1)
            case .notApplicable: say("not applicable")
            case .notTracked: say("not tracked")
            case .unavailable: say("unavailable")
            }
            say(store.verlaufGlyphs(days: 14, now: moment).map { "\($0)" }.joined(separator: ","))
            say(store.inventoryItems?.count ?? -1, store.inventorySummary?.dosesRemaining ?? -1, store.details?.doseChanges.count ?? -1)
            await store.loadMoreIntakes()
            say(store.intakes.count, store.hasMoreIntakes)
            let id = store.intakes[0].id
            let original = store.applyOptimisticMark(eventId: id, status: .skipped, now: moment)
            say(store.intakes[0].skipped, wire(store.intakes[0].takenAt))
            if let original { store.rollbackOptimisticMark(eventId: id, original: original) }
            say(store.intakes[0].skipped, wire(store.intakes[0].takenAt))
        }
    }
}

@MainActor private func sayPage(_ store: ChartDetailStore, after step: String) {
    say("after", step, word(store.error), store.isLoading, store.queryKey)
    say("  points", store.chartPoints.count, store.chartPoints.first?.value ?? 0, store.chartPoints.last?.secondary ?? 0, wire(store.latestPoint?.at))
    say("  readings", store.recentInRange.count, store.sourceCountsForRange.map { "\($0.source.rawValue) \($0.count)" }.joined(separator: ","))
    say("  mean", rounded(store.stats?.mean), rounded(store.stats?.min), rounded(store.stats?.max), rounded(store.median), rounded(store.diastolicStats?.mean), rounded(store.diastolicMedian))
    say("  change", rounded(store.rangeChange?.delta), store.rangeChange?.trend?.rawValue ?? "-", store.rangeChange?.sentiment?.rawValue ?? "-", store.rangeChange?.unit ?? "-")
    say("  assessment", store.findings?.text ?? "-", rounded(store.metricSummary?.mean))
    switch store.dataState {
    case .unknown: say("  unknown")
    case .loading: say("  loading")
    case let .empty(reason): say("  empty", "\(reason)".prefix(6))
    case let .ready(latest, samples): say("  ready", wire(latest.recordedAt), samples.count)
    }
}

@MainActor private func chart() async {
    await flow("store.bloodPressure", answers: { method, path in path == "/api/measurements" || path == "/api/measurements/series" ? nil : reads(method, path) }) { w in
        let store = ChartDetailStore(
            kind: .bloodPressure, measurementsRepo: MeasurementsRepository(api: w.api, outbox: w.outbox), insightsRepo: MetricInsightsRepository(api: w.api), resolveLocale: { "en" }
        )
        await store.load()
        sayPage(store, after: "a month")
        store.range = .week
        await store.load()
        sayPage(store, after: "a week")
        store.sourceFilter = .withings
        await store.load()
        sayPage(store, after: "one source")
        store.sourceFilter = nil
        store.range = .month
        await store.load()
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = berlin
        store.choosePartOfDay(.morning)
        await store.loadPartOfDay(now: moment, calendar: calendar)
        say(store.activePartOfDay?.rawValue ?? "-", store.partOfDayChart.isUnsupported, "\(store.partOfDayChart.phase)", store.chartCardPoints.count)
    }
}

private func rounded(_ value: Double?) -> String { value.map { "\(($0 * 1000).rounded() / 1000)" } ?? "-" }

@MainActor func storeFlows() async {
    await doses()
    await corrections()
    await detail()
    await chart()
}
