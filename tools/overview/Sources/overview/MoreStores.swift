import Foundation
@testable import HealthLogCore

// The stores that hold what the repositories read, step by step.

/// What the stores with a clock take for now.
nonisolated(unsafe) var clock = noon

func moreStoreFlows() async throws {
    try await flow("home.digestStore") { w in await digestSteps(w) }
    try await flow("home.hintsStore") { w in await hintSteps(w) }
    try await flow("home.hintsStore.refused") { w in await refusedHintSteps(w) }
    try await flow("home.scoreStore") { w in await scoreSteps(w) }
    try await flow("home.scoreConfigStore") { w in await scoreConfigSteps(w) }
    try await flow("home.scoreConfigStore.refused") { w in await scoreConfigSteps(w) }
    try await flow("records.store") { w in await recordSteps(w) }
    try await flow("sharing.links") { w in await linkSteps(w) }
    try await flow("sharing.links.refused") { w in await linkSteps(w) }
    try await flow("coach.stores") { w in await coachStoreSteps(w) }
    try await flow("coach.stores.refused") { w in await coachStoreSteps(w) }
    try await flow("insights.stores") { w in await insightStoreSteps(w) }
    try await flow("insights.briefingStore") { w in await briefingSteps(w) }
}

private func list(_ words: some Sequence<String>) -> String { words.joined(separator: ",") }

@MainActor
private func say(_ step: String, _ store: DailyDigestStore) {
    let shown = switch store.presentation {
    case .loading: "loading"
    case .data: "data"
    case .morning: "morning"
    case .hidden: "hidden"
    case .error: "error"
    }
    say(step, [
        shown, "items \(list(store.digest?.worthALook.map(\.itemKey) ?? []))", "asks \(list(store.shownAsks.map(\.itemKey)))",
        "held \(list(store.heldAskKeys.sorted()))", "loaded \(store.hasLoadedOnce) \(store.isLoading) \(store.coachActionInFlight)", "error \(word(store.error))",
        "later \(list(store.activeToDoHolds().keys.sorted()))",
    ])
}

@MainActor
func digestSteps(_ w: World) async {
    clock = noon
    UserDefaults.standard.removeObject(forKey: DailyDigestStore.toDoHoldsKey)
    let store = DailyDigestStore(repo: DailyDigestRepository(api: w.api, featureKeys: { features }))
    store.profileTimeZoneProvider = { berlin.timeZone }
    store.now = { clock }
    store.morningOffered = { false }
    say("before", store)
    await store.load()
    say("loaded", store)
    await store.refreshIfStale()
    say("stillFresh", store)
    store.morningOffered = { true }
    clock = noon.addingTimeInterval(6 * 60)
    await store.refreshIfStale()
    say("aged", store)
    let asks = store.shownAsks.map(\.itemKey)
    say("asks", asks)
    say("notWritten", await store.settleAsk(itemKey: "ask-1") { false })
    say("afterNo", store)
    say("written", await store.settleAsk(itemKey: "ask-1") { true })
    say("afterYes", store)
    say("later", await store.askLater(itemKey: "ask-2", dismissKey: "ask-2:later"))
    await store.reloadIfAskWasOpened()
    store.noteAskOpened()
    await store.reloadIfAskWasOpened()
    await store.dismiss(itemKey: "milestone:30d")
    say("dismissed", store)
    await store.coachCheckinKeep(planId: "plan-1")
    await store.coachCheckinLetGo(planId: "plan-1")
    store.snoozeToDo(key: "dose", until: clock.addingTimeInterval(3600))
    store.snoozeToDo(key: "gone", until: clock.addingTimeInterval(-1))
    say("snoozed", store)
    say("stored", DailyDigestStore.readHolds(.standard).keys.sorted())
    clock = noon.addingTimeInterval(86400)
    await store.refreshIfStale()
    say("nextDay", store)
    store.clearOnLogout()
    say("gone", store)
}

@MainActor
private func say(_ step: String, _ store: DismissedHintsStore) {
    let held = store.snapshot
    say(step, [list(held.server), list(held.dismiss), list(held.restore), list(held.localOnly), list(store.effectiveList)])
}

@MainActor
private func hintsStore(_ w: World) -> DismissedHintsStore {
    UserDefaults.standard.removeObject(forKey: DismissedHintsStore.defaultsKeyPrefix + "hermetic-user")
    return DismissedHintsStore(transport: DismissedHintsRepository(api: w.api), userID: { "hermetic-user" }, isOpen: { true })
}

@MainActor
func hintSteps(_ w: World) async {
    let store = hintsStore(w)
    say("before", store)
    await store.refresh()
    say("read", store)
    await store.dismiss(DismissedHint(.labsChanges))
    say("closed", store)
    await store.dismiss(DismissedHint(.correlationSeasonal, member: "STEPS")!)
    say("member", store)
    say("isClosed", [store.isDismissed(DismissedHint(.labsChanges, member: "x")!), store.isDismissed(DismissedHint(.aiSetup))].map { "\($0)" })
    await store.restore(DismissedHint(.labsChanges))
    say("back", store)
    store.clearOnLogout()
    say("gone", store)
}

@MainActor
func refusedHintSteps(_ w: World) async {
    let store = hintsStore(w)
    await store.dismiss(DismissedHint(.aiSetup))
    say("keptHere", store)
    await store.restore(DismissedHint(.aiSetup))
    say("back", store)
}

@MainActor
func scoreSteps(_ w: World) async {
    let store = HealthScoreStore(repo: AnalyticsRepository(api: w.api))
    var told = [String]()
    store.onScoreDidChange = { told.append($0.map { "\($0.score)" } ?? "none") }
    await store.load()
    say("score", ["\(store.score?.score ?? -1)", "error \(word(store.error))", "\(store.isLoading)"])
    await store.loadPillars()
    await store.loadPillars()
    say("pillars", store.pillarReport?.pillars.map { "\($0.id.rawValue) \($0.score.map { "\($0)" } ?? "-") \($0.reason ?? "-")" })
    await store.loadHistory()
    await store.loadHistory()
    say("history", store.history)
    say("notice", store.score?.compositionNotice?.isShowable)
    say("dismissed", await store.dismissCompositionNotice())
    say("noticeAfter", store.score?.compositionNotice?.isShowable)
    say("again", await store.dismissCompositionNotice())
    store.clearOnLogout()
    say("told", told)
}

@MainActor
private func say(_ step: String, _ store: HealthScoreConfigStore) {
    let outcome = switch store.outcome {
    case .idle: "idle"
    case .saved: "saved"
    case let .refused(reason): "refused \(reason.rawValue)"
    case .failed: "failed"
    }
    say(step, [
        "offered \(list(store.offeredPillars.map(\.rawValue)))", "chosen \(list(store.selection.map(\.rawValue).sorted()))", "\(store.hasChanges) \(store.loadFailed)", outcome,
    ])
}

@MainActor
func scoreConfigSteps(_ w: World) async {
    let store = HealthScoreConfigStore(repo: HealthScoreConfigRepository(api: w.api))
    say("before", store)
    await store.load()
    say("loaded", store)
    store.toggle(.bloodPressure, isOn: true)
    store.toggle(.sleep, isOn: false)
    say("changed", store)
    await store.save()
    say("saved", store)
    store.clearOnLogout()
    say("gone", store)
}

@MainActor
func recordSteps(_ w: World) async {
    clock = noon
    let store = PersonalRecordsStore(repo: PersonalRecordsRepository(api: w.api), clock: { clock })
    await store.load()
    say("records", store.enrichedRecords.map {
        "\($0.id) \($0.bucket.rawValue) \($0.kind?.rawValue ?? "-") \($0.previousValue.map { "\($0)" } ?? "-") \($0.delta?.percent.map { "\($0)" } ?? "-") \($0.impressiveness)"
    })
    say("hero", store.heroRecord?.id)
    for bucket in TimeBucket.allCases {
        store.selectedBucket = bucket
        say("bucket.\(bucket.rawValue)", store.visibleRecords.map(\.id))
    }
    say("streaks", store.streakRecords.map(\.id))
    await store.revalidateIfStale()
    // Days of a year with both changes of the clock, a gap, a day without steps and two readings on one day.
    let first = berlin.date(from: DateComponents(year: 2026, month: 3, day: 25))!
    let totals: [Double] = [9000, 10000, 12000, 15000, 11000, 10000, 9999, 0, 20000, 20000]
    var points = totals.enumerated().map { index, value in
        SeriesPoint(id: "p\(index)", at: berlin.date(byAdding: .day, value: index, to: first)!.addingTimeInterval(12 * 3600), value: value, secondary: nil)
    }
    points.append(SeriesPoint(id: "p6b", at: berlin.date(byAdding: .day, value: 6, to: first)!.addingTimeInterval(20 * 3600), value: 1, secondary: nil))
    let autumn = berlin.date(from: DateComponents(year: 2026, month: 10, day: 24))!
    points += (0 ..< 3).map { SeriesPoint(id: "o\($0)", at: berlin.date(byAdding: .day, value: $0, to: autumn)!, value: 10000, secondary: nil) }
    for (name, some) in [("all", points), ("autumn", Array(points.suffix(3))), ("one", Array(points.prefix(2))), ("none", [])] {
        say("steps.\(name)", StreakComputer.derive(points: some, kind: .steps, userId: "u", now: noon, calendar: berlin).map {
            "\($0.id) \($0.value) \(moment($0.achievedAt)) \($0.externalId ?? "-") \($0.sourceMeasurementId ?? "-")"
        })
    }
    say("noSteps", StreakComputer.derive(points: points, kind: .weight, userId: "u", now: noon, calendar: berlin).count)
}

@MainActor
private func say(_ step: String, _ store: ShareLinkStore) {
    say(step, [
        "links \(list(store.links.map(\.id)))", "active \(list(store.activeLinks.map(\.id)))", "retired \(list(store.retiredLinks.map(\.id)))",
        "fresh \(store.freshToken != nil) \(store.freshPassphrase != nil) \(store.freshShareUrl != nil) \(store.freshQrUrl != nil) \(store.freshProtected) \(store.freshLinkLabel ?? "-")",
        "error \(store.error != nil)", "again \(store.stepUp.isRequested)", "\(store.isLoading) \(store.isCreating)",
        "leaves \(list(store.offeredLeaves)) \(store.leafVocabulary.count) \(store.hasSelectionVocabulary)",
    ])
}

@MainActor
func linkSteps(_ w: World) async {
    let store = ShareLinkStore(repo: ShareLinkRepository(api: w.api), capabilities: ServerCapabilitiesRepository(api: w.api))
    await store.load()
    say("loaded", store)
    await store.loadSelectionVocabulary()
    say("vocabulary", store)
    let body = CreateShareLinkBody(label: "Practice", rangeStart: "2026-09-24", rangeEnd: nil, expiresAt: "2027-01-22T00:00:00.000Z", selection: ReportSelection(leaves: ["WEIGHT"]))
    say("create", await store.create(body))
    say("created", store)
    // The proof goes along once.
    store.stepUp.supply("proof-1")
    say("createWithProof", await store.create(body))
    say("createWithoutProof", await store.create(body))
    store.clearFreshToken()
    say("handedOn", store)
    await store.revoke(id: "link-1")
    say("revoked", store)
    store.clearError()
    store.clearOnLogout()
    say("gone", store)
}

@MainActor
private func say(_ step: String, _ store: CoachConversationHistoryStore) {
    say(step, [
        list(store.conversations.map(\.id)), "selected \(store.selected?.id ?? "-")", "more \(store.canLoadMore)", "off \(store.isCoachDisabled)",
        "errors \(store.error != nil) \(store.deleteError != nil)", "\(store.didLoad) \(store.isLoading) \(store.isLoadingDetail)",
    ])
}

@MainActor
private func say(_ step: String, _ store: CoachFactsStore) {
    say(step, [
        list(store.groupedByCategory.map { "\($0.category):\($0.facts.map(\.id).joined(separator: "+"))" }), "off \(store.isCoachDisabled)", "error \(store.error != nil)", "\(store.didLoad) \(store.isLoading)",
    ])
}

@MainActor
func coachStoreSteps(_ w: World) async {
    let history = CoachConversationHistoryStore(repo: CoachConversationHistoryRepository(api: w.api))
    await history.load()
    say("history", history)
    await history.loadMore()
    say("more", history)
    await history.openConversation(id: "conversation-1")
    say("opened", history)
    await history.deleteConversation(id: "conversation-1")
    say("deleted", history)
    await history.deleteConversation(id: "nobody")
    history.clearDeleteError()
    history.clearError()
    history.clearOnLogout()
    say("gone", history)
    let facts = CoachFactsStore(repo: CoachFactsRepository(api: w.api))
    await facts.load()
    say("facts", facts)
    if let first = facts.facts.first { await facts.forget(first) }
    say("forgot", facts)
    await facts.forgetAll()
    say("forgotAll", facts)
}

@MainActor
func insightStoreSteps(_ w: World) async {
    let derived = DerivedInsightsStore(repo: DerivedMetricsRepository(api: w.api))
    await derived.load()
    say("derived", ["\(derived.metrics.count)", list(derived.presentable.map(\.metric)), "\(derived.hasLoaded) \(derived.warming) \(derived.isLoading)"])
    await derived.loadSameTimeBaseline()
    await derived.loadSameTimeBaseline()
    say("sameTime", ["\(derived.sameTimeBaseline?.metric ?? "-")", "\(derived.sameTimeBaselineSettled)"])
    derived.clearOnLogout()
    let patterns = CorrelationsDiscoveryStore(repo: CorrelationsDiscoveryRepository(api: w.api), patterns: PatternsRepository(api: w.api))
    func look(_ step: String) {
        say(step, [
            "shown \(list(patterns.presentable.map(\.id)))", "closed \(list(patterns.dismissedPairs.map(\.id)))", "failed \(patterns.loadFailed) \(patterns.actionError != nil)",
            "pending \(patterns.pendingIDs.count)", "back \(list(patterns.resurfacedIDs.sorted()))",
        ])
    }
    await patterns.load()
    look("patterns")
    if let first = patterns.presentable.first { await patterns.setDismissed(true, for: first) }
    look("closed")
    await patterns.refresh()
    look("resurfaced")
    if let hidden = patterns.dismissedPairs.first { await patterns.setDismissed(false, for: hidden) }
    look("without an id")
    patterns.clearOnLogout()
    look("gone")
}

@MainActor
private func say(_ step: String, _ store: DailyBriefingStore) {
    let empty = switch store.emptyState {
    case nil: "text"
    case .preparing?: "preparing"
    case .withheld?: "withheld"
    case let .failed(failureClass)?: "failed \(failureClass ?? "-")"
    case DailyBriefingEmptyState.none?: "none"
    }
    say(step, [
        empty, "paragraph \(store.paragraphContent != nil)", "fallback \(store.isUsingSummaryFallback)", "provider \(store.hasNoProvider)", "error \(word(store.error))",
        "\(store.isLoading) \(store.isGenerating) \(store.pollBudgetSpent)", "advice \(list(store.sortedRecommendations.map { "\($0.severity.rawValue)" }))",
    ])
}

@MainActor
func briefingSteps(_ w: World) async {
    clock = noon
    let dashboard = DashboardRepository(api: w.api)
    let store = DailyBriefingStore(repo: InsightsRepository(api: w.api))
    store.now = { clock }
    store.profileTimeZoneProvider = { berlin.timeZone }
    store.snapshotFetch = { try await dashboard.snapshotBriefing() }
    store.revalidationDelays = [.zero, .zero]
    store.sleep = { _ in }
    say("before", store)
    store.briefingAvailable = { false }
    await store.load()
    say("off", store)
    store.briefingAvailable = { true }
    store.consentGate = { false }
    await store.load()
    store.consentGate = { true }
    // Nobody looks: the server is asked once.
    await store.load()
    await store.awaitRevalidation()
    say("read", store)
    store.surfaceAppeared()
    await store.awaitRevalidation()
    say("askedOften", store)
    await store.refreshIfStale()
    clock = noon.addingTimeInterval(16 * 60)
    store.surfaceDisappeared()
    await store.refreshIfStale()
    await store.awaitRevalidation()
    say("aged", store)
    await store.refresh()
    say("written", store)
    store.clearOnLogout()
    say("gone", store)
}
