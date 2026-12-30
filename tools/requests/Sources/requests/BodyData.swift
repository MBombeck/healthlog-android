// Labs, documents, imaging, metrics of one's own, readings, the journals of a
// medication, nutrition and workouts: every read and every write once.
import Foundation
@testable import HealthLogCore

private let marker = #"{"id":"bio-1","name":"Ferritin","unit":"µg/L","lowerBound":30,"upperBound":400,"panel":"Iron","hasContext":true,"context":"fasting","hidden":false,"createdAt":"2026-01-01T00:00:00.000Z","updatedAt":"2026-01-02T00:00:00.000Z","aliases":["Ferritin (S)"]}"#
private let lab = #"{"id":"lab-1","biomarkerId":"bio-1","panel":"Iron","analyte":"Ferritin","value":21.5,"unit":"µg/L","referenceLow":30,"referenceHigh":400,"takenAt":"2026-12-01T00:00:00.000Z","source":"MANUAL","hasNote":true,"rangeStatus":"below","createdAt":"2026-12-01T09:00:00.000Z","updatedAt":"2026-12-01T09:00:00.000Z"}"#
private let labDetail = lab.dropLast() + #","note":"after a cold"}"#

private let document = #"{"id":"doc-1","kind":"LAB_RESULT","title":"Blood count","filename":"scan.pdf","mimeType":"application/pdf","byteSize":120345,"status":"STORED","providerType":null,"reportDate":null,"documentDate":"2026-12-01","errorReason":null,"factCount":2,"pendingCount":1,"conditionLinks":[{"episodeId":"ep-1","name":"Cold"}],"servingClass":"inline","createdAt":"2026-12-02T08:00:00.000Z","updatedAt":"2026-12-02T08:00:00.000Z"}"#
private let documentDetail = #"{"document":\#(document),"facts":[{"id":"fact-1","factType":"OBSERVATION","status":"PENDING","confidence":0.8,"needsReview":true,"data":{"name":"Ferritin","value":21.5},"provenance":{"sourceText":"Ferritin 21,5","page":1,"confidence":0.8},"committedRecordId":null,"committedRecordType":null}]}"#

private let exam = #"{"id":"exam-1","modality":"MRI","performedAt":"2026-11-20T12:00:00.000Z","side":"LEFT","bodyPart":"Knee","facility":"Radiology","requestingDoctor":null,"conclusion":"No finding","documents":[{"id":"doc-1","label":"Report","date":"2026-11-21","mimeType":"application/pdf"}],"createdAt":"2026-11-21T08:00:00.000Z","updatedAt":"2026-11-21T08:00:00.000Z"}"#

private let metric = #"{"id":"metric-1","name":"Back pain","unit":"points","targetLow":0,"targetHigh":3,"decimals":0,"description":null,"correlationEnabled":true,"createdAt":"2026-01-01T00:00:00.000Z","updatedAt":"2026-01-01T00:00:00.000Z","latest":{"value":2,"unit":"points","measuredAt":"2026-12-20T08:00:00.000Z"},"entryCount":7}"#
private let entry = #"{"id":"entry-1","customMetricId":"metric-1","value":2,"unit":"points","measuredAt":"2026-12-20T08:00:00.000Z","note":"evening","createdAt":"2026-12-20T08:00:00.000Z"}"#

private func reading(_ id: String, _ type: String, _ value: Double, _ unit: String) -> String {
    #"{"id":"\#(id)","type":"\#(type)","value":\#(value),"unit":"\#(unit)","measuredAt":"2026-12-23T08:00:00.000Z","notes":"after sport","source":"MANUAL"}"#
}

private let box = #"{"id":"box-1","userId":"hermetic-user","medicationId":"med-1","state":"ACTIVE","unitsTotal":4,"unitsRemaining":4,"containerType":"PEN","manufacturer":"Mounjaro","doseStrength":"5 mg"}"#
private let sideEffect = #"{"id":"log-1","userId":"hermetic-user","medicationId":"med-1","category":"GASTROINTESTINAL","entry":"NAUSEA","severity":2,"occurredAt":"2026-12-22T18:00:00.000Z","notes":"after dinner","createdAt":"2026-12-22T19:00:00.000Z","updatedAt":"2026-12-22T19:00:00.000Z"}"#
private let doseChange = #"{"doseChange":{"id":"dose-1","effectiveFrom":"2026-12-01T00:00:00.000Z","doseValue":5,"doseUnit":"mg","note":"on Tuesday","clientId":"step-1"}}"#

private let workout = #"{"id":"workout-1","sportType":"RUNNING","startedAt":"2026-12-20T07:00:00.000Z","endedAt":"2026-12-20T07:42:00.000Z","durationSec":2520,"distanceM":7012.4,"activeEnergyKcal":512,"avgHr":148,"maxHr":171,"source":"APPLE_HEALTH","externalId":"hk-1"}"#
private let workoutDetail = workout.dropLast() + #","minHr":92,"stepCount":7420,"elevationM":55.5,"pauseDurationSec":30,"canonicalId":"workout-1","route":{"geometry":{"type":"LineString","coordinates":[[7.2162,51.4818,96],["broken"],[7.2170,51.4822]]},"sampleTimestamps":["2026-12-20T07:00:00Z",{"t":"2026-12-20T07:00:05Z","speedMs":2.8,"hr":120},{"speedMs":3}]},"samples":{"sampleCount":3,"samples":[{"t":"2026-12-20T07:00:00Z","hr":92},{"hr":100},{"t":"2026-12-20T07:00:10Z","hr":118,"power":230}]},"hrSeries":{"source":"workout_series","bucketSec":30,"envelope":true,"points":[{"tSec":0,"mean":101,"min":92,"max":118},{"tSec":30}]},"zones":{"model":"tanaka","hrMax":184,"zones":[{"zone":1,"lowBpm":92,"highBpm":110,"seconds":120},{"zone":5,"lowBpm":166,"highBpm":null,"seconds":95.5},{"zone":2}]},"splits":[{"km":1,"durationSec":352,"paceSecPerKm":352}],"sportContext":{"count":14,"avgDurationSec":2400,"avgDistanceM":6800.5,"avgAvgHr":146},"performance":{"aerobicTrainingEffect":3.4,"trainingLoad":"high","avgPowerW":231}}"#

private let visit = #"{"id":"visit-1","occurredAt":"2027-01-12T09:30:00.000Z","status":"PLANNED","kind":"THERAPY","practitioner":{"name":"Dr. A","specialty":"PHYSIOTHERAPY","practice":null},"preparation":{"from":"2026-10-01","to":"2027-01-12","basis":"later_rule","since":{"occurredAt":"2026-10-01T08:00:00.000Z","kind":7,"practitionerName":"Dr. A"},"capped":"no"},"series":{"id":"series-1","title":"Back","sessionNumber":3,"plannedSessions":6}}"#
private let series = #"{"id":"series-1","title":"Back","kind":"THERAPY","plannedSessions":6,"startsOn":"2026-12-01","validUntil":"2027-02-28","endedOn":null,"status":"ACTIVE","sessions":{"done":2,"booked":1,"cancelled":0,"remaining":4},"firstSessionAt":"2026-12-02T09:30:00.000Z","nextSessionAt":"2027-01-12T09:30:00.000Z","prescriber":{"id":"doc-a","name":" ","practice":"Practice A"},"performer":{"name":"nobody"},"condition":{"id":"ep-1","label":"Back pain","redacted":false},"note":"mornings","visits":[\#(visit),{"id":"broken"}]}"#
private let checkup = #"{"id":"rem-1","label":"Teeth","measurementType":null,"intervalDays":180,"rrule":null,"anchorDate":"2026-01-01T00:00:00.000Z","endsOn":null,"origin":"LATER","notifyHour":9,"location":"Clinic","nextDueAt":"2027-01-01T08:00:00.000Z","lastSatisfiedAt":"2026-07-01T08:00:00.000Z","snoozedUntil":null,"lastSkippedAt":"2026-06-01T08:00:00.000Z","skipCount":1,"enabled":true}"#

private let bodyAnswers: (String, String) -> (Int, String)? = { method, path in
    switch (method, path) {
    case ("GET", "/api/labs"): sent(#"{"results":[\#(lab),{"id":"broken"}],"meta":{"total":2,"limit":100,"offset":0}}"#)
    case ("GET", "/api/labs/overview"): sent(#"{"markers":[{"key":"bio-1","count":3,"trend":[20,null,21.5],"latest":\#(lab)}],"categories":[{"key":"iron","label":"Iron","markerKeys":["bio-1"],"counts":{"inRange":0,"below":1,"above":0,"unknown":0},"status":"below"}],"grouped":true}"#)
    case ("GET", "/api/settings/module-list-layout"): sent(#"{"lists":{"labs":{"groupBy":"panel","groupsOpen":"collapsed"},"workouts":{"summary":false,"summaryMeasure":"load"}}}"#)
    case ("PUT", "/api/settings/module-list-layout"): sent(#"{"lists":{"workouts":{"summary":true,"summaryMeasure":"later_word"}}}"#)
    case ("GET", "/api/biomarkers"): sent(#"{"biomarkers":[\#(marker)],"customPanels":["Iron"]}"#)
    case (_, "/api/labs/lab-1"), ("POST", "/api/labs"): method == "DELETE" ? sent(#"{"deleted":true}"#) : method == "GET" ? sent(String(labDetail)) : sent(lab)
    case ("POST", "/api/labs/restore"): sent(#"{"restored":2}"#)
    case (_, "/api/biomarkers/bio-1"), ("POST", "/api/biomarkers"): method == "DELETE" ? sent(#"{"deleted":true}"#) : sent(marker)
    case ("POST", "/api/biomarkers/bio-1/merge"): sent(#"{"dryRun":true,"target":\#(marker),"sources":[{"id":"bio-2","name":"Ferritin (S)","unit":"ng/mL","readingCount":4,"conversion":"factor"}],"movedReadings":4,"convertedReadings":4,"aliasesAdded":["Ferritin (S)"],"mergeId":null,"adoptedPanel":null}"#)
    case ("GET", "/api/documents/inbound"): sent(#"{"documents":[\#(document),{"kind":"IMAGING"}],"nextCursor":"next-1"}"#)
    case ("GET", "/api/documents/inbound/usage"): sent(#"{"usedBytes":1000,"quotaBytes":5000000000,"maxFileBytes":20000000,"acceptedExtensions":["pdf","jpg"],"linkedEpisodes":[{"episodeId":"ep-1","name":"Cold"}],"assistAvailable":true,"contentIndex":{"enabled":true,"indexedCount":3,"totalCount":4},"deletedCount":1}"#)
    case ("GET", "/api/documents/inbound/deleted"): sent(#"{"documents":[{"id":"doc-9","kind":"later_kind","title":"Old letter","filename":"a.pdf","deletedAt":"2026-12-20T08:00:00.000Z","purgeAt":"2027-01-19T08:00:00.000Z"}],"graceDays":30}"#)
    case ("DELETE", "/api/documents/inbound/doc-1"): sent(#"{"discarded":true}"#)
    case ("DELETE", "/api/documents/inbound/doc-9/purge"), ("POST", "/api/documents/inbound/doc-9/purge"): sent(#"{"id":"doc-9","purged":true}"#)
    case ("POST", "/api/documents/inbound/bulk"): sent(#"{"results":[{"id":"doc-1","ok":true,"error":null},{"id":"doc-2","ok":false,"error":"not_found"}]}"#)
    case ("POST", "/api/documents/inbound/doc-1/suggest"): sent(#"{"suggestions":{"title":"Blood count","kind":"LAB_RESULT","documentDate":"2026-12-01"}}"#)
    case ("POST", "/api/documents/inbound/doc-1/summary"): sent(#"{"summary":"Iron is low.","text":null}"#)
    case ("POST", "/api/documents/inbound/doc-1/index"): sent(#"{"documentId":"doc-1","indexed":true,"tokenCount":812}"#)
    case ("GET", "/api/documents/inbound/doc-1/chat"): sent(#"{"conversations":[{"id":"chat-1","title":"Iron","updatedAt":"2026-12-22T08:00:00.000Z","messageCount":2}]}"#)
    case (_, "/api/record-settings/documents"): sent(#"{"recordId":"hermetic-user","settings":{"autoAiRead":true}}"#)
    case (_, let p) where p.hasPrefix("/api/documents/inbound/doc-1"): sent(documentDetail)
    case ("GET", ImagingRoutePaths.collection): sent(#"{"exams":[\#(exam),{"modality":"CT"}]}"#)
    case ("DELETE", let p) where p.contains("imaging"): (204, "")
    case (_, let p) where p.contains("imaging"): sent(exam)
    case ("GET", "/api/custom-metrics"): sent(#"{"customMetrics":[\#(metric)]}"#)
    case ("GET", "/api/custom-metrics/metric-1/entries"): sent(#"{"entries":[\#(entry)],"meta":{"total":7,"limit":100,"offset":0}}"#)
    case ("DELETE", let p) where p.hasPrefix("/api/custom-metrics"): sent(#"{"deleted":true}"#)
    case (_, let p) where p.hasPrefix("/api/custom-metrics/metric-1/entries"): sent(entry)
    case (_, let p) where p.hasPrefix("/api/custom-metrics"): sent(metric)
    case ("GET", "/api/measurements/series-batch"): sent(#"{"series":{"PULSE":[{"value":62.5,"measuredAt":"2026-12-21","count":40,"minValue":48,"maxValue":131},{"value":"high"}]}}"#)
    case ("PUT", "/api/measurements/dia-1"): sent(reading("dia-1", "BLOOD_PRESSURE_DIA", 81, "mmHg"))
    case ("PUT", "/api/measurements/sys-1"): sent(reading("sys-1", "BLOOD_PRESSURE_SYS", 124, "mmHg"))
    case ("DELETE", let p) where p.hasPrefix("/api/measurements"): (204, "")
    case ("POST", "/api/measurements/bulk-delete"): sent(#"{"deleted":3}"#)
    case ("POST", "/api/measurements/restore"): sent(#"{"restored":3}"#)
    case (_, let p) where p == "/api/measurements" && method == "POST" || p == "/api/measurements/row-1": sent(reading("row-1", "WEIGHT", 81.4, "kg"))
    case ("GET", "/api/user/thresholds"): sent(#"{"effective":{"WEIGHT":{"range":{"greenMin":70,"greenMax":80,"orangeMin":65,"orangeMax":85},"isOverride":true,"default":{"greenMin":60,"greenMax":78},"bounds":{"min":30,"max":300}},"PULSE":{"min":55,"max":90},"ODD":7},"overrides":{"WEIGHT":{"min":70,"max":80}}}"#)
    case (_, "/api/user/thresholds"): sent(#"{"overrides":{"PULSE":{"min":50,"max":85}}}"#)
    case ("GET", "/api/medications/med-1/side-effects"): sent(#"{"items":[\#(sideEffect)],"meta":{"total":1}}"#)
    case ("POST", "/api/medications/med-1/side-effects"): sent(sideEffect)
    case ("DELETE", let p) where p.hasPrefix("/api/medications/med-1/glp1/dose-changes") && !p.hasSuffix("dose-1"): (204, "")
    case ("DELETE", let p) where p.hasPrefix("/api/medications/med-1"): sent(#"{"id":"gone","deleted":true}"#)
    case (_, let p) where p.hasPrefix("/api/medications/med-1/inventory"): sent(box)
    case (_, let p) where p.hasPrefix("/api/medications/med-1/glp1"): sent(doseChange)
    case (_, "/api/medications/med-1/intake/intake-1"): sent(saved)
    case (_, "/api/auth/me/injection-site-prefs"): sent(#"{"globalExcludedInjectionSites":["UPPER_ARM_LEFT","LATER_PLACE"]}"#)
    case ("GET", "/api/nutrients"): sent(#"{"windowDays":90,"nutrients":[{"nutrient":"magnesium","unit":"mg","latestDay":"2026-12-22","latestAmount":412.5,"daysWithData":18,"latestBySource":{"APPLE_HEALTH":212.5,"SUPPLEMENT":200,"LATER":1},"upperLimit":{"value":250,"unit":"mg","scope":"supplemental","form":"magnesium_salts","source":"EFSA"},"latestAboveUpperLimit":false},{"nutrient":"later_code","unit":"mg","latestDay":"2026-12-22","latestAmount":3,"daysWithData":1},{"unit":"mg"}]}"#)
    case ("GET", "/api/nutrients/daily"): sent(#"{"nutrient":"magnesium","unit":"mg","windowDays":30,"days":[{"day":"2026-12-21","amount":0},{"day":"2026-12-22","amount":412.5,"bySource":{"APPLE_HEALTH":412.5},"aboveUpperLimit":false}],"reference":{"kind":"AI","direction":"target","value":350,"source":"EFSA 2015"},"personalTarget":{"value":380,"direction":"target"}}"#)
    case (_, "/api/nutrients/targets"): sent(#"{"targets":{"magnesium":{"value":380,"direction":"target"},"sodium":{"value":2000,"direction":"later"}}}"#)
    case ("POST", "/api/nutrients/water"): sent(#"{"day":"2026-12-23","nutrient":"water","source":"MANUAL","amount":500,"unit":"ml"}"#)
    case ("GET", "/api/nutrients/energy-balance"): sent(#"{"windowDays":30,"days":[{"day":"2026-12-22","intakeKcal":2100,"restingKcal":1700,"restingEstimated":true,"activeKcal":520,"expenditureKcal":2220,"balanceKcal":-120,"trendKcal":-80.5,"partial":false},{"day":"2026-12-23","intakeKcal":600,"partial":true},{"intakeKcal":1}],"summary":{"daysWithBalance":1,"meanIntakeKcal":2100,"meanExpenditureKcal":2220,"meanBalanceKcal":-120},"estimateGaps":["height"]}"#)
    case ("GET", "/api/workouts"): sent(#"{"workouts":[\#(workout)],"meta":{"total":61,"limit":50,"offset":0,"droppedDuplicates":2},"sports":[{"sportType":"RUNNING","count":40},{"count":1}],"sources":["APPLE_HEALTH",""]}"#)
    case ("GET", "/api/workouts/workout-1"): sent(String(workoutDetail))
    case ("GET", "/api/activity/calendar"): sent(#"{"start":"2026-12-01","available":{"steps":true,"load":"yes"},"summary":{"steps":{"value":180500,"change":0.18},"load":{"value":"-"}}}"#)
    case (_, "/api/auth/me/workout-routes"): sent(#"{"storeWorkoutRoutes":true}"#)
    case ("GET", "/api/encounters"): sent(#"{"upcoming":[\#(visit),{"id":"broken"}]}"#)
    case (_, let p) where p.hasPrefix("/api/encounters"): sent(visit)
    case ("GET", "/api/day/notable"): sent(#"{"from":"2026-10-01","to":"2026-12-23","anchor":"2026-10-01","observations":[{"date":"2026-12-01","kind":"trend","type":"WEIGHT","since":"2026-11-01","days":30},{"kind":"broken"}],"changes":[{"date":"2026-12-02","kind":"MEDICATION","id":"med-1","title":"Ramipril","count":2}]}"#)
    case ("GET", "/api/treatment-series"): sent(#"{"series":[\#(series),{"title":"broken"}]}"#)
    case ("DELETE", let p) where p.hasPrefix("/api/treatment-series"): sent(#"{"deleted":true}"#)
    case (_, let p) where p.hasPrefix("/api/treatment-series"): sent(series)
    case ("GET", "/api/practitioners"): sent(#"[{"id":"doc-a","name":"Dr. A","specialty":"PHYSIOTHERAPY","practice":null},{"name":"nobody"}]"#)
    case ("GET", "/api/measurement-reminders"): sent("[\(checkup)]")
    case ("DELETE", let p) where p.hasPrefix("/api/measurement-reminders"): (204, "")
    case ("GET", let p) where p.hasSuffix("/history"): sent(#"{"events":[{"id":"ev-1","kind":"SATISFIED","occurredAt":"2026-07-01T08:00:00.000Z","onTime":true,"source":"later_path","createdAt":"2026-07-01T08:00:01.000Z"}],"meta":{"total":1,"limit":20,"offset":0}}"#)
    case (_, let p) where p.hasSuffix("/complete"): sent(#"{"completed":false,"reminder":\#(checkup)}"#)
    case (_, let p) where p.hasSuffix("/skip"): sent(#"{"skipped":true,"reminder":\#(checkup)}"#)
    case (_, let p) where p.hasSuffix("/snooze"): sent(#"{"reminder":\#(checkup)}"#)
    case (_, let p) where p.hasPrefix("/api/measurement-reminders"): sent(checkup)
    default: nil
    }
}

@MainActor
func bodyDataFlows() async {
    await flow("body.labs", answers: bodyAnswers) { w in
        let repo = LabsRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.labs().results { say(row.id, row.analyte, row.value ?? -1, row.unit, row.rangeStatus.rawValue, row.takenAt, row.hasNote) }
        _ = try await repo.labs(biomarkerId: "bio-1", analyte: "Ferritin", panel: "Iron", from: "2026-01-01", to: "2026-12-31", limit: 50, offset: 50, sortDir: "asc")
        let overview = try await repo.labsOverview()
        say(overview?.grouped ?? false, overview?.markers.first?.trend.count ?? 0, overview?.categories.first?.counts.below ?? 0)
        let layout = try await repo.labsListLayout()
        say(layout?.groupBy?.rawValue ?? "-", layout?.groupsOpen.rawValue ?? "-")
        for row in try await repo.biomarkers().biomarkers { say(row.id, row.name, row.lowerBound ?? -1, row.upperBound ?? -1, row.aliases.joined(separator: ","), row.context ?? "-") }
        try await say(repo.labDetail(id: "lab-1").note ?? "-")
        _ = try await repo.biomarker(id: "bio-1")
        _ = try await repo.createLab(LabResultCreate(biomarkerId: "bio-1", value: 21.5, takenAt: "2026-12-01", note: "after a cold"), idempotencyKey: key, clientEntityId: "new-1")
        _ = try await repo.createLab(LabResultCreate(panel: "Iron", analyte: "Transferrin", valueText: "negative", unit: "g/L", referenceLow: 2, referenceHigh: 3.6, takenAt: "2026-12-01", source: "OCR"), clientEntityId: "new-1")
        _ = try await repo.updateLab(id: "lab-1", LabResultPatch(panel: .clear, value: 22, referenceLow: .set(25), takenAt: "2026-12-02", note: .clear))
        try await repo.deleteLab(id: "lab-1")
        try await say(repo.restoreLabs(ids: ["lab-1", "lab-2"]))
        _ = try await repo.createBiomarker(BiomarkerCreate(name: "Ferritin", unit: "µg/L", lowerBound: 30, context: "fasting", panel: "Iron"), clientEntityId: "new-1")
        _ = try await repo.updateBiomarker(id: "bio-1", BiomarkerPatch(name: "Ferritin", upperBound: .clear, context: .set("sober"), hidden: true, aliases: ["Ferritin (S)"]))
        let merge = try await repo.mergeBiomarkers(into: "bio-1", sourceIds: ["bio-2"], dryRun: true)
        say(merge.movedReadings, merge.sources.first?.conversion.rawValue ?? "-", merge.aliasesAdded.joined(separator: ","))
        try await say(repo.markerHistory(biomarkerId: "bio-1", analyte: nil).count)
        try await repo.deleteBiomarker(id: "bio-1")
    }
    await flow("body.documents", answers: bodyAnswers) { w in
        let consent = DocumentAIConsentLeaseProvider { DocumentAIConsentLease(ownerUserID: "hermetic-user", bearerToken: "bearer-1", scope: .serverManaged) }
        let repo = DocumentsRepository(api: w.api, externalAIConsent: consent)
        let page = try await repo.list(filter: DocumentListFilter(q: "iron", kinds: [.labResult, .imaging], episodeId: "ep-1", year: 2026), cursor: "c-1", limit: 20)
        for row in page.documents { say(row.id, row.kind.rawValue, row.title ?? "-", row.byteSize, row.status.rawValue, row.conditionLinks.count, row.servingClass.rawValue) }
        say(page.nextCursor ?? "-")
        let usage = try await repo.usage()
        say(usage.usedBytes, usage.quotaBytes, usage.acceptedExtensions.joined(separator: ","), usage.assistAvailable, usage.contentIndex?.indexedCount ?? -1, usage.deletedCount ?? -1)
        let detail = try await repo.detail(id: "doc-1")
        say(detail.facts.first?.factType.rawValue ?? "-", detail.facts.first?.provenance?.page ?? -1, detail.facts.first?.data.count ?? 0)
        _ = try await repo.update(id: "doc-1", .title("Blood count"))
        _ = try await repo.update(id: "doc-1", .title(nil))
        _ = try await repo.update(id: "doc-1", .kind(.imaging))
        _ = try await repo.update(id: "doc-1", .documentDate("2026-12-01"))
        _ = try await repo.update(id: "doc-1", .episodeIds(["ep-1"]))
        try await say(repo.delete(id: "doc-1"))
        _ = try await repo.restore(id: "doc-1")
        let bulk = try await repo.bulk(ids: ["doc-1", "doc-2"], action: .linkEpisode, episodeId: "ep-1")
        say(bulk.results.map { "\($0.id):\($0.ok)" }.joined(separator: ","))
        _ = try await repo.bulk(ids: ["doc-1"], action: .setKind, kind: .referral)
        let deleted = try await repo.deletedDocuments()
        say(deleted.data.documents.first?.kind.rawValue ?? "-", deleted.data.graceDays ?? -1)
        try await say(repo.purge(id: "doc-9"))
        let suggestion = try await repo.suggest(id: "doc-1", preferRun: false)
        say(suggestion.title ?? "-", suggestion.kind?.rawValue ?? "-", suggestion.documentDate ?? "-")
        try await say(repo.summary(id: "doc-1", mode: .summary, preferRun: false).summary ?? "-")
        _ = try await repo.summary(id: "doc-1", mode: .text, text: DocumentAiTextRequest(text: "Ferritin 21,5", kind: .labResult), preferRun: false)
        if case let .list(list) = try await repo.chatHistory(id: "doc-1") { say(list.conversations.first?.title ?? "-", list.conversations.first?.messageCount ?? -1) }
        let settings = RecordSettingsRepository(api: w.api)
        try await say(settings.documentSettings().autoAiRead)
        try await say(settings.setAutoAiRead(false).autoAiRead)
    }
    await flow("body.imaging", answers: bodyAnswers) { w in
        let repo = ImagingRepository(api: w.api)
        for row in try await repo.list() { say(row.id, row.performedAt, row.bodyPart ?? "-", row.side?.rawValue ?? "-", row.documents.count) }
        let exam = try await repo.exam(id: "exam-1")
        _ = try await repo.create(ImagingExamCreate(modality: exam.modality, day: "2026-11-20", side: .right, bodyPart: "Knee", facility: nil, requestingDoctor: "Dr. A", conclusion: nil, documentIds: ["doc-1"], dateOnly: false), idempotencyKey: key)
        _ = try await repo.create(ImagingExamCreate(modality: exam.modality, day: "2026-11-20", side: nil, bodyPart: nil, facility: nil, requestingDoctor: nil, conclusion: nil, documentIds: [], dateOnly: true), idempotencyKey: key)
        _ = try await repo.update(id: "exam-1", ImagingExamPatch(from: exam, modality: exam.modality, day: "2026-11-22", side: nil, bodyPart: "Knee", facility: "Clinic", requestingDoctor: "Dr. A", conclusion: nil, documentIds: ["doc-1", "doc-2"], dateOnly: true))
        try await repo.delete(id: "exam-1")
    }
    await flow("body.customMetrics", answers: bodyAnswers) { w in
        let repo = CustomMetricsRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.customMetrics().customMetrics { say(row.id, row.name, row.targetHigh ?? -1, row.decimals ?? -1, row.latest?.value ?? -1, row.entryCount, row.correlationEnabled) }
        _ = try await repo.customMetric(id: "metric-1")
        let page = try await repo.entries(metricID: "metric-1")
        say(page.meta.total, page.entries.first?.note ?? "-")
        _ = try await repo.createMetric(CustomMetricCreate(name: "Back pain", unit: "points", targetLow: 0, targetHigh: 3, decimals: 0, description: "in the evening", correlationEnabled: true), clientEntityId: "new-1")
        _ = try await repo.updateMetric(id: "metric-1", CustomMetricPatch(name: "Back", targetLow: .clear, targetHigh: .set(4), decimals: .set(1), description: .clear, correlationEnabled: false))
        _ = try await repo.createEntry(metricID: "metric-1", CustomMetricEntryCreate(value: 2, measuredAt: "2026-12-20T08:00:00Z", note: "evening"), clientEntityId: "new-1")
        _ = try await repo.updateEntry(metricID: "metric-1", entryID: "entry-1", CustomMetricEntryPatch(value: 3, note: .clear))
        try await repo.deleteEntry(metricID: "metric-1", entryID: "entry-1")
        try await repo.deleteMetric(id: "metric-1")
    }
    await flow("body.readings", answers: bodyAnswers) { w in
        let repo = MeasurementsRepository(api: w.api, outbox: w.outbox)
        func row(_ kind: MetricKind, _ value: MeasurementValue, note: String? = nil, context: GlucoseContext? = nil) -> HealthLogCore.Measurement {
            HealthLogCore.Measurement(id: "manual-1", kind: kind, recordedAt: now, value: value, note: note, source: .manual, glucoseContext: context)
        }
        try await say(repo.create(row(.weight, .scalar(81.4), note: "after sport")).id)
        let pressure = try await repo.create(row(.bloodPressure, .bloodPressure(systolic: 124, diastolic: 81), note: "after sport"))
        say(pressure.id, pressure.bloodPressureDiastolicId ?? "-")
        _ = try await repo.create(row(.glucose, .scalar(98)))
        _ = try await repo.create(row(.glucose, .scalar(98), context: .afterMeal))
        for kind in [MetricKind.pulse, .spo2, .bodyFat, .bodyTemperature, .bodyWater, .boneMass, .restingHeartRate, .hrv, .vo2Max, .respiratoryRate, .painNRS, .gripStrength, .waistCircumference] { _ = try await repo.create(row(kind, .scalar(7))) }
        _ = try await repo.update(id: "row-1", patch: MeasurementPatch(value: 80, measuredAt: slot, clearsNotes: true), kind: .weight)
        _ = try await repo.update(id: "row-1", patch: MeasurementPatch(value: 98, measuredAt: slot, notes: "sober", glucoseContext: .fasting, sendsGlucoseContext: true), kind: .glucose)
        _ = try await repo.update(id: "row-1", patch: MeasurementPatch(value: 98, sendsGlucoseContext: true), kind: .glucose)
        let edited = try await repo.update(id: "sys-1", patch: MeasurementPatch(value: 124, measuredAt: slot, notes: "sober", diastolic: 81), kind: .bloodPressure, diastolicId: "dia-1")
        say(edited.id, edited.value, edited.bloodPressureDiastolicId ?? "-", edited.note ?? "-")
        try await repo.delete(id: "row-1")
        try await say(repo.bulkDelete(ids: ["a", "day:2026-12-01", "b", "c"]))
        try await say(repo.restore(ids: ["a", "b"]))
        try await repo.deleteByExternalIDs(["hk-1", "hk-2"])
        for day in try await repo.dailyPulse(from: slot, to: now) ?? [] { say(wire(day.day), day.mean, day.count, day.min ?? -1, day.max ?? -1) }
        let thresholds = UserThresholdsRepository(api: w.api, outbox: w.outbox)
        let bands = try await thresholds.fetch()
        for (name, band) in bands.effective.sorted(by: { $0.key < $1.key }) { say(name, band.min, band.max) }
        say(bands.defaults["WEIGHT"]?.max ?? -1, bands.overrides.count)
        try await say(thresholds.update(["PULSE": ThresholdRange(min: 50, max: 85)]).overrides.count)
        _ = try await thresholds.reset(.pulse)
    }
    await flow("body.journals", answers: bodyAnswers) { w in
        let repo = MedicationTherapyLogRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.sideEffects(medicationID: "med-1", sinceDays: 90) { say(row.id, row.entry, row.severity, wire(row.occurredAt), row.notes ?? "-") }
        _ = try await repo.createSideEffect(medicationID: "med-1", body: MedicationSideEffectCreate(entry: "NAUSEA", severity: 2, occurredAt: slot, notes: "after dinner"))
        try await repo.deleteSideEffect(medicationID: "med-1", logID: "log-1")
        _ = try await repo.createInventoryItem(medicationID: "med-1", body: MedicationInventoryCreate(unitsTotal: 4, containerType: .pen, manufacturer: "Mounjaro", doseStrength: "5 mg", purchasedAt: slot))
        _ = try await repo.updateInventoryItem(medicationID: "med-1", itemID: "box-1", patch: MedicationInventoryPatch(markAsFirstUseAt: .set(slot), printedExpiry: .clear, unitsRemaining: 2.5))
        _ = try await repo.updateInventoryItem(medicationID: "med-1", itemID: "box-1", patch: MedicationInventoryPatch(markAsUsedUp: true))
        try await repo.deleteInventoryItem(medicationID: "med-1", itemID: "box-1")
        let steps = Glp1DoseChangeRepository(api: w.api, medications: MedicationsRepository(api: w.api, outbox: w.outbox))
        let step = try await steps.create(medicationID: "med-1", step: Glp1DoseChangeCreate(effectiveFrom: slot, doseValue: 5, note: nil, clientId: "step-1"))
        say(step.id, step.doseValue, wire(step.effectiveFrom), step.clientId ?? "-")
        _ = try await steps.update(medicationID: "med-1", doseChangeID: "dose-1", patch: Glp1DoseChangePatch(effectiveFrom: slot, doseValue: 7.5, doseUnit: "mg", note: .null))
        try await steps.delete(medicationID: "med-1", doseChangeID: "dose-1")
        try await steps.delete(medicationID: "med-1", clientId: "step-1")
        _ = try await steps.setInjectionSite(medicationID: "med-1", intakeID: "intake-1", site: .thighLeft)
        _ = try await steps.setInjectionSite(medicationID: "med-1", intakeID: "intake-1", site: nil)
        let prefs = InjectionSitePrefsRepository(api: w.api)
        try await say(prefs.fetch().map(\.rawValue).joined(separator: ","))
        _ = try await prefs.update(excluded: [.armLeft, .abdomenLeftUpper])
    }
    await flow("body.nutrition", answers: bodyAnswers) { w in
        let repo = NutrientReadRepository(api: w.api, outbox: w.outbox)
        let overview = try await repo.overview(days: 90)
        say(overview.windowDays)
        for row in overview.nutrients { say(row.rawNutrient, row.nutrient.rawValue, row.latestAmount, row.latestBySource?.visibleParts.count ?? -1, row.upperLimit?.resolvedScope.rawValue ?? "-") }
        let series = try await repo.dailySeries(nutrient: .magnesium)
        say(series.latestNonEmptyDay?.day ?? "-", series.reference?.value ?? -1, series.personalTarget?.value ?? -1)
        try await say(repo.targets().targets.keys.sorted().joined(separator: ","))
        _ = try await repo.updateTargets(NutrientTargetsPatchDTO(targets: ["magnesium": NutrientPersonalTarget(value: 380, direction: .target), "sodium": nil]))
        try await say(repo.quickAddWater(amountMl: 500, mode: .add, day: "2026-12-23").amount)
        let balance = try await EnergyBalanceRepository(api: w.api).read(days: 3)
        say(balance.days.count, balance.headlineKcal ?? -1, balance.headlineIsTrend, balance.completeDays.count, balance.runningDay?.day ?? "-", balance.estimatedDayCount, balance.hasIntake)
    }
    await flow("body.workouts", answers: bodyAnswers) { w in
        let repo = WorkoutsRepository(api: w.api, outbox: w.outbox)
        let page = try await repo.list()
        say(page.meta.total, page.meta.droppedDuplicates, page.workouts.first?.distanceM ?? -1, page.sports?.count ?? -1, page.sources?.joined(separator: ",") ?? "-")
        _ = try await repo.list(limit: 20, offset: 40, since: slot, until: now, sportType: "RUNNING")
        let row = try await repo.workout(id: "workout-1")
        say(row.minHr ?? -1, row.stepCount ?? -1, row.route?.geometry.coordinates.count ?? -1, row.route?.samples?.count ?? -1, row.samples?.samples.count ?? -1, row.hrSeries?.points.count ?? -1)
        say(row.zones?.zones.count ?? -1, row.splits?.first?.paceSecPerKm ?? -1, row.sportContext?.count ?? -1, row.performance?.aerobicTrainingEffect ?? -1, row.performance?.trainingLoad ?? -1, row.performance?.hasFigures ?? false)
        let month = try await repo.activityMonthSummary()
        say(month.start, month.available.steps, month.available.load, month.summary.steps?.change ?? -1, month.summary.load?.value ?? -1)
        let layout = try await repo.workoutsSummaryLayout()
        say(layout?.summary ?? true, layout?.measure.rawValue ?? "-")
        let saved = try await repo.saveWorkoutsSummaryLayout(WorkoutsListLayoutPut(summary: true))
        say(saved?.summary ?? false, saved?.measure.rawValue ?? "-")
        _ = try await repo.saveWorkoutsSummaryLayout(WorkoutsListLayoutPut(summaryMeasure: .load))
        let routes = WorkoutRoutesSettingRepository(api: w.api)
        try await say(routes.fetch().storeWorkoutRoutes)
        _ = try await routes.update(storeWorkoutRoutes: false)
    }
    await flow("body.visits", answers: bodyAnswers) { w in
        let encounters = EncountersRepository(api: w.api)
        for row in try await encounters.upcoming().upcoming {
            say(row.id, wire(row.occurredAt), row.status ?? "-", row.practitioner?.specialty ?? "-", row.preparation?.from ?? "-", row.preparation?.since?.kind ?? "-", row.preparation?.capped ?? false)
            say(row.series?.title ?? "-", row.series?.sessionNumber ?? -1, row.series?.plannedSessions ?? -1)
        }
        let notable = try await encounters.notableSinceLastVisit()
        say(notable.from, notable.observations.count, notable.changes.first?.title ?? "-", notable.changes.first?.count ?? -1)
        let repo = TreatmentSeriesRepository(api: w.api)
        for row in try await repo.list() {
            say(row.id, row.title ?? "-", row.plannedSessions ?? -1, row.isOpen, row.sessions?.remaining ?? -1, wire(row.nextSessionAt), row.prescriber?.displayName ?? "-", row.performer?.id ?? "-", row.condition?.label ?? "-")
        }
        let series = try await repo.series(id: "series-1")
        say(series.visits.count)
        var draft = TreatmentSeriesDraft(editing: nil, today: now)
        draft.title = " Back "
        draft.prescriberId = "doc-a"
        draft.episodeId = "ep-1"
        draft.note = " mornings "
        _ = try await repo.create(draft.createBody(), idempotencyKey: key)
        var change = TreatmentSeriesDraft(editing: series, today: now)
        change.title = "Shoulder"
        change.plannedSessions = nil
        change.validUntil = nil
        change.prescriberId = nil
        change.note = ""
        _ = try await repo.update(id: "series-1", change.patch(against: series))
        _ = try await repo.update(id: "series-1", TreatmentSeriesDraft.endBody(ended: true, today: now))
        _ = try await repo.update(id: "series-1", TreatmentSeriesDraft.endBody(ended: false, today: now))
        let visits = VisitsRepository(api: w.api)
        var session = VisitCreate(occurredAt: slot, status: "DONE")
        session.kind = series.kind
        session.seriesId = "series-1"
        _ = try await visits.create(session, idempotencyKey: key)
        var ended = VisitPatch()
        ended.status = .set("DONE")
        ended.seriesId = .clear
        _ = try await visits.update(id: "visit-1", ended)
        for row in try await PractitionersRepository(api: w.api).list() { say(row.id, row.reference.displayName ?? "-") }
        try await repo.delete(id: "series-1")

        let reminders = MeasurementReminderRepository(api: w.api)
        for row in try await reminders.list() { say(row.id, row.label, row.intervalDays ?? -1, row.origin.rawValue, wire(row.nextDueAt), row.skipCount, row.enabled) }
        _ = try await reminders.create(MeasurementReminderCreate(label: "Teeth", measurementType: nil, cadence: .interval(180), anchorDate: slot, notifyHour: 9, location: " ", enabled: true), idempotencyKey: key)
        _ = try await reminders.create(MeasurementReminderCreate(label: "Blood", measurementType: "WEIGHT", cadence: .rrule("FREQ=YEARLY"), anchorDate: nil, notifyHour: 8, location: " Clinic ", enabled: false), idempotencyKey: key)
        _ = try await reminders.update(id: "rem-1", patch: MeasurementReminderUpdate(label: "Teeth", intervalDays: .clear, rrule: .set("FREQ=YEARLY"), anchorDate: .set(slot), location: .clear))
        _ = try await reminders.satisfy(id: "rem-1")
        try await say(reminders.complete(id: "rem-1").completed)
        try await say(reminders.skip(id: "rem-1").skipped)
        _ = try await reminders.snooze(id: "rem-1", until: "2027-01-04")
        let history = try await reminders.history(id: "rem-1", limit: 20, offset: 0)
        say(history.meta.total, history.events.first?.kind.wireValue ?? "-", history.events.first?.source.wireValue ?? "-", history.events.first?.onTime ?? false)
        try await reminders.delete(id: "rem-1")
    }
}
