import Foundation
import SwiftUI
@testable import HealthLogCore

// The stores of the start page, the timeline and the page that shares, run
// over the same requests: what a page would show after each step. They are not
// part of HealthLogCore; generate.sh puts their files beside this one.

/// Not the one of Foundation.
public typealias Measurement = HealthLogCore.Measurement
protocol HLRangeOption {}
enum DoctorReportStrings { static func bundle(for _: ReportLocale) -> Bundle? { .main } }

/// Noon in Berlin on the day before Christmas Eve.
let noon = ISO8601DateFormatter().date(from: "2026-12-23T11:00:00Z")!
let berlin: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Europe/Berlin")!
    return calendar
}()

func word(_ error: HLError?) -> String {
    switch error {
    case nil: "-"
    case let .server(status, code, _): "server \(status) \(code ?? "-")"
    default: "other"
    }
}

func storeFlows() async throws {
    try await flow("coach.settings") { w in try await coachSettingsSteps(w) }
    try await flow("home.layout") { w in await layoutSteps(w) }
    try await flow("home.layout.refused") { w in await refusedLayoutSteps(w) }
    try await flow("home.tiles") { w in await tileSteps(w) }
    try await flow("timeline.store") { w in await timelineSteps(w) }
    try await flow("timeline.refused") { w in await refusedTimelineSteps(w) }
    try await flow("sharing.form") { w in await sharingSteps(w) }
}

func coachSettingsSteps(_ w: World) async throws {
    let repo = AICoachSettingsRepository(api: w.api)
    await said("documents") { try await repo.fetchDocumentsAutoAiRead() }
    await said("documentsOn") { try await repo.setDocumentsAutoAiRead(true) }
    await said("privacy") { try await repo.fetchInsightsPrivacyMode() }
    await said("privacyRaw") { try await repo.setInsightsPrivacyMode(.raw); return "done" }
    await said("disabled") { try await repo.fetchDisableCoach() }
    await said("disable") { try await repo.setDisableCoach(true) }
    await said("window") { try await repo.fetchCoachDefaultWindow() }
    await said("token") { await repo.currentCoachPrefsToken() }
    await said("windowSet") { try await repo.setCoachDefaultWindow(.last30days) }
    await said("reminders") { try await repo.setReminderSuggestionsEnabled(false); return "done" }
    await said("reasoning") { try await repo.setCoachReasoning(.medium) }
}

/// A row for each widget: id, place, shown on the start page, pinned to the row.
private func rows(_ layout: DashboardWidgetLayout) -> [String] {
    layout.widgets.map { "\($0.id) \($0.order) \($0.effectiveTileVisible) \($0.isRowPinned)" }
}

@MainActor
private func say(_ step: String, _ store: DashboardLayoutStore) {
    say(step, rows(store.layout) + [
        "pinned \(store.recentlyPinnedIds.sorted().joined(separator: ","))", "error \(word(store.error))", "today \(store.todayCardVisible)",
        "expanded \(store.tilesExpanded)", "kinds \(store.enabledHeroItemKinds.map(\.rawValue).joined(separator: ",")) \(store.hasExplicitHeroItemKindSelection)",
        "rings \(store.selectedScoreRings.map(\.rawValue).joined(separator: ",")) \(store.hasExplicitScoreRingSelection)",
        "order \(store.heroRingOrder.map(\.rawValue).joined(separator: ","))",
    ])
}

@MainActor
private func layoutStore(_ w: World, migrated: Bool) -> DashboardLayoutStore {
    UserDefaults.standard.set(migrated, forKey: DashboardLayoutStore.defaultsMigrationKey)
    return DashboardLayoutStore(repo: DashboardRepository(api: w.api, heroItemKindsDeclared: { false }, featureKeys: { features }))
}

@MainActor
func layoutSteps(_ w: World) async {
    let store = layoutStore(w, migrated: false)
    say("before", store)
    // An older layout: the seven are turned on and what it does not know is put behind the last one.
    await store.load()
    say("loaded", store)
    say("migrated", UserDefaults.standard.bool(forKey: DashboardLayoutStore.defaultsMigrationKey))
    await store.load()
    await store.toggleTileVisible(forId: "weight")
    say("hidden", store)
    say("pin", await store.setPinned(forId: "sleep", pinned: true))
    say("unpin", await store.setPinned(forIds: ["pulse", "restingHeartRate"], pinned: false))
    say("unpinned", store)
    await store.reorder(["bp", "weight", "nobody"])
    await store.setScoreRings(selected: [.sleepScore, .readiness], heroOrder: nil)
    await store.setScoreRings(selected: [.readiness, .sleepScore], heroOrder: [.healthScore, .readiness, .sleepScore])
    await store.setHeroRings([.sleepScore, .healthScore])
    await store.setEnabledHeroItemKinds([])
    await store.setTodayCardVisible(false)
    await store.setTilesExpanded(true)
    await store.setTilesExpanded(false)
    say("rowPin", await store.setRowPinned(forId: "weight", pinned: true))
    say("rowPinNobody", await store.setRowPinned(forId: "nobody", pinned: true))
    await store.resetToDefaults()
    say("reset", store)
    store.clearOnLogout()
    say("gone", store)
}

@MainActor
func refusedLayoutSteps(_ w: World) async {
    let store = layoutStore(w, migrated: true)
    await store.load()
    say("pin", await store.setPinned(forId: "sleep", pinned: true))
    say("refused", store)
    await store.setTilesExpanded(true)
    say("closed", store)
}

@MainActor
private func say(_ step: String, _ store: DashboardStore) {
    let states = store.metricStates.map { kind, state -> String in
        var line = "\(kind.rawValue) \(DashboardStore.stateTag(state))"
        if case let .ready(latest, samples) = state { line += " \(latest.id) \(latest.value.primaryComponent) \(samples.count)" }
        return line
    }.sorted()
    let tiles = store.summary?.metrics.map { "\($0.id) \($0.latestValue.map { "\($0)" } ?? "-") \($0.sparkline)" } ?? []
    let hidden = store.summary?.metrics.filter {
        DashboardEmptyTilePolicy.shouldAutoHide($0, states: store.metricStates, fanOutSettledAt: store.fanOutSettledAt, now: noon.addingTimeInterval(2))
    }.map(\.id) ?? []
    say(step, states + tiles + ["hidden \(hidden.joined(separator: ","))", "settled \(store.fanOutSettledAt.map(moment) ?? "-")", "error \(word(store.error))"])
}

@MainActor
func tileSteps(_ w: World) async {
    let store = DashboardStore(repo: DashboardRepository(api: w.api))
    let readings = MeasurementsRepository(api: w.api, outbox: w.outbox)
    let layout = DashboardWidgetLayout(widgets: [
        DashboardWidgetConfig(id: "weight", visible: true, tileVisible: true, order: 0), DashboardWidgetConfig(id: "bp", visible: true, tileVisible: true, order: 1),
        DashboardWidgetConfig(id: "pulse", visible: true, tileVisible: true, order: 2), DashboardWidgetConfig(id: "hrv", visible: true, tileVisible: true, order: 3),
        DashboardWidgetConfig(id: "glucose", visible: true, tileVisible: false, order: 4), DashboardWidgetConfig(id: "steps", visible: true, tileVisible: true, order: 5),
    ])
    await store.load()
    say("loaded", store)
    store.synthesiseMissingTiles(layout: layout)
    say("places", store)
    let moods = [(0, 5), (1, 2), (2, 4), (3, 1), (3, 3), (9, 5)].enumerated().map { index, entry in
        MoodEntry(id: "mood-\(index)", recordedAt: noon.addingTimeInterval(Double(-entry.0) * 86400), score: entry.1)
    }
    let kinds: [MetricKind] = [.weight, .bloodPressure, .pulse, .restingHeartRate, .hrv, .hrvRMSSD, .steps, .mood, .bmi]
    await store.refreshMetricStates(kinds: kinds, measurementsRepo: readings, moodEntries: moods, now: noon)
    say("read", store)
    if case let .ready(_, samples)? = store.metricStates[.mood] { say("mood", samples.map { "\($0.id) \(moment($0.recordedAt)) \($0.value.primaryComponent)" }) }
    // What was ready stays ready.
    store.commitStates([.weight: .empty(reason: .noData), .steps: .ready(latest: samples(1)[0], samples: samples(1))])
    say("again", store)
    say("slots", DashboardPulseTileSource.slots(for: store.summary?.metrics ?? [], digest: nil, restingState: store.metricStates[.restingHeartRate], pulseTileVisible: true, hrvMeasure: .hrvRMSSD)
        .map { "\($0.layoutKind.rawValue) \($0.metric.id)" })
    store.clearOnLogout()
    say("gone", store)
}

private func samples(_ count: Int) -> [Measurement] {
    (0 ..< count).map { Measurement(id: "step-\($0)", kind: .steps, recordedAt: noon, value: .scalar(4000)) }
}

@MainActor
private func say(_ step: String, _ store: TimelineStore) {
    let phase = switch store.phase {
    case .idle: "idle"
    case .loading: "loading"
    case let .loaded(read): "loaded \(read.lanes.count) \(read.series.count)"
    case .moduleOff: "moduleOff"
    case .refused: "refused"
    case .failed: "failed"
    }
    say(step, [
        phase, store.period.rawValue, "\(TimelineDay.key(store.window.from)) \(TimelineDay.key(store.window.to))",
        "day \(store.summaryDay.map(TimelineDay.key) ?? "-")", "\(store.isRefreshing)", store.values.joined(separator: ","),
        store.hiddenLanes.map(\.rawValue).sorted().joined(separator: ","),
    ])
}

@MainActor
private func timelineStore(_ w: World) -> TimelineStore {
    UserDefaults.standard.removeObject(forKey: TimelinePreferences.valuesKey)
    UserDefaults.standard.removeObject(forKey: TimelinePreferences.hiddenLanesKey)
    let repository = TimelineRepository(api: w.api)
    return TimelineStore(today: { TimelineDay.number("2026-12-23")! }) { zoom, from, to, values in
        try await repository.fetchTimeline(zoom: zoom, from: from, to: to, values: values)
    }
}

@MainActor
func timelineSteps(_ w: World) async {
    let store = timelineStore(w)
    say("before", store)
    say("off", await store.load(moduleOn: false))
    say("load", await store.load(moduleOn: nil))
    say("quarter", store)
    for period in TimelinePeriod.allCases {
        store.choose(period)
        say("choose.\(period.rawValue)", store)
        await store.load(moduleOn: true)
        say("read.\(period.rawValue)", store)
    }
    store.choose(.quarter)
    store.zoom(from: store.window, scale: 2, anchor: 0.25)
    say("closer", store)
    store.zoom(from: store.window, scale: 0.01, anchor: 0.5)
    say("farther", store)
    store.zoom(from: store.window, scale: 1000, anchor: 1.5)
    say("closest", store)
    store.pan(from: store.window, days: -40)
    say("earlier", store)
    store.pan(from: store.window, days: 400)
    say("later", store)
    store.choose(.month)
    store.selectedDay = TimelineDay.number("2026-12-02")
    store.setValue("WEIGHT", shown: false)
    store.setValue("symptom:head", shown: true)
    store.setLane(.documents, shown: false)
    store.setLane(.visits, shown: false)
    store.setLane(.visits, shown: true)
    await store.load(moduleOn: true)
    say("chosen", store)
    say("on", await store.switchOn { true })
    guard let read = store.read else { return }
    let today = TimelineDay.number("2026-12-23")!
    for day in ["2026-12-02", "2026-11-22", "2026-10-15", "2026-12-23"] {
        say("summary.\(day)", TimelineSummary.make(read: read, day: TimelineDay.number(day)!, today: today, hidden: [.visits]))
    }
    for (name, window) in [("year", TimelinePeriod.year), ("month", .month)].map({ ($0.0, $0.1.window(today: today, dataFrom: nil)) }) {
        say("tracks.\(name)", TimelineLaneTrack.tracks(read: read, window: window, today: today, hidden: [.allergies]) { "\($0.kind.rawValue) \($0.label)" })
        say("days.\(name)", window.monthStarts.map(TimelineDay.key) + window.yearStarts.map(TimelineDay.key))
        for width in [0.0, 80, 200, 400, 800, 4000] {
            let step = TimelineAxisStep.step(window: window, width: width)
            say("axis.\(name).\(Int(width))", ["\(step)"] + step.starts(in: window).map(TimelineDay.key))
        }
    }
    say("doses", TimelineMedicationGroup.groups(read.items(of: .medications)).map { group in
        [group.key, group.label] + ["2026-01-01", "2026-05-01", "2026-12-01"].map { group.dose(on: $0) ?? "-" } + group.strayDoses.map(\.id)
    })
    say("young", [-10, -40, -400].map { TimelinePeriod.youngRecordWindow(TimelinePeriod.quarter.window(today: today, dataFrom: nil), dataFrom: today + $0, today: today) })
    say("fractions", [0.0, 0.5, 0.999, 1, 2, -1].map { store.window.day(atFraction: $0) } + [store.window.span])
}

@MainActor
func refusedTimelineSteps(_ w: World) async {
    let store = timelineStore(w)
    say("refused", await store.load(moduleOn: true))
    say("state", store)
    say("off", await store.switchOn { false })
}

private func words(_ issues: [UnifiedSharingStore.ExpiryIssue]) -> String {
    issues.map { issue in
        switch issue {
        case .missing: "missing"
        case .notInFuture: "notInFuture"
        case let .tooFarAhead(maxDays): "tooFarAhead \(maxDays)"
        }
    }.joined(separator: ",")
}

@MainActor
private func say(_ step: String, _ store: UnifiedSharingStore) {
    say(step, [
        store.outputForm?.rawValue ?? "-", store.offeredLeaves.joined(separator: ","), store.currentSelection.leaves.joined(separator: ","),
        "dropped \(store.droppedForForm.joined(separator: ","))", "\(store.periodDays) \(store.includeCharts) \(store.needsSectionChoice)",
        store.expiresAt.map(moment) ?? "-", "expiry \(words(store.validateExpiry()))",
    ])
}

@MainActor
func sharingSteps(_ w: World) async {
    let profile = ReportSelectionStore(capabilities: ServerCapabilitiesRepository(api: w.api), profiles: ReportSelectionRepository(api: w.api))
    let store = UnifiedSharingStore(profile: profile, form: .link, now: { noon }, calendar: berlin)
    say("before", store)
    say("linkBefore", store.shareLinkBody() == nil)
    await store.load()
    // The insurance is in the saved profile, and no link may carry it.
    say("link", store)
    say("linkWithoutLabel", store.shareLinkBody() == nil)
    store.linkLabel = "  Dr. Example \n"
    say("linkBody", store.shareLinkBody().map { [$0.label, $0.rangeStart, $0.rangeEnd ?? "-", $0.expiresAt] + $0.selection.leaves })
    store.linkLabel = String(repeating: "👩‍👩‍👧", count: 120)
    say("longest", store.shareLinkBody() == nil)
    store.linkLabel += "x"
    say("tooLong", store.shareLinkBody() == nil)
    store.linkLabel = "Practice"
    for (name, date) in [("past", noon), ("cap", berlin.date(byAdding: .day, value: 90, to: noon)!), ("tooFar", berlin.date(byAdding: .day, value: 90, to: noon)!.addingTimeInterval(1))] {
        store.expiresAt = date
        say("expiry.\(name)", [words(store.validateExpiry()), "\(store.shareLinkBody() == nil)"])
    }
    store.expiresAt = nil
    say("expiry.none", words(store.validateExpiry()))
    store.chooseLookBack(365)
    store.setOutputForm(.pdf)
    store.practiceName = "  "
    say("pdf", store.pdfArguments(locale: "de").map { ["\($0.days)", $0.locale, $0.practiceName ?? "-"] + $0.selection.leaves })
    store.practiceName = " Practice "
    say("practice", store.pdfArguments(locale: "de")?.practiceName)
    say("notZip", store.packageRequest() == nil)
    store.setOutputForm(.zip)
    store.selectAll()
    say("all", store)
    store.includeCharts = false
    say("zip", store.packageRequest().map { ["\($0.range?.days ?? 0)", "\($0.includeCharts ?? true)"] + $0.selection.leaves })
    store.clearSelection()
    say("nothing", ["\(store.packageRequest() == nil)", "\(store.isDocumentsOnly)", "\(store.needsSectionChoice)"])
    store.toggle("WEIGHT")
    store.setOutputForm(.fhir)
    say("fhir", await store.prepareFHIRScope())
    say("after", store)
    store.setOutputForm(.link)
    await store.save()
    say("saved", store)
    say("languages", ReportLocale.allCases.map { "\($0.rawValue) \($0.exportServerCode(serverAcceptsDutch: false)) \($0.exportServerCode(serverAcceptsDutch: true, serverAcceptsKorean: true, serverAcceptsSpanish: true, serverAcceptsRussian: true, serverAcceptsChinese: true))" })
}
