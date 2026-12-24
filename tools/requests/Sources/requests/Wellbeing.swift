// What the pages of mood, mental health and cycle ask for, and what they make
// of the answers. The world of the UI tests has few of them, so they are here.
import Foundation
@testable import HealthLogCore

private let mood = #"{"id":"mood-1","mood":"GUT","tags":["Sport","note:old"],"tagKeys":["happy"],"moodLoggedAt":"2026-12-23T06:00:00.000Z","source":"WEB","note":"Coffee with a friend","ratedFactors":[{"key":"factor_stress","rating":2}],"droppedTagKeys":["gone"],"droppedFactorKeys":null}"#
private let tag = #"{"key":"custom:abc","labelKey":"custom:abc","icon":"Star","kind":"binary","custom":true,"label":"Garden","usageCount":3}"#
private let group = #"{"key":"custom-group","labelKey":null,"label":"Mine","icon":"Leaf","custom":true,"tags":[\#(tag)]}"#
private let layout = #"{"groupOrder":["feelings","custom"],"placements":{"custom":["custom:abc"]},"updatedAt":"2026-12-20T08:00:00.000Z"}"#
private let check = #"{"id":"check-1","instrument":"PHQ9","locale":"en","version":"1","totalScore":11,"severityBand":"moderate","item9Flagged":true,"crisisShownAt":null,"takenAt":"2026-12-22T09:00:00.000Z","createdAt":"2026-12-22T09:00:01.000Z","source":"WEB"}"#
private let day = #"{"id":"day-1","date":"2026-12-22","cycleId":"cycle-1","flow":"LIGHT","intermenstrualBleeding":false,"basalBodyTempC":36.52,"temperatureExcluded":false,"ovulationTest":null,"cervicalMucus":"STICKY","sexualActivity":true,"protectedSex":true,"symptoms":[{"key":"cramps","severity":2},{"key":"headache","severity":null}],"note":"Slept badly","contraceptive":null}"#
private let profile = #"{"goal":"GENERAL_HEALTH","cycleTrackingEnabled":true,"rawChartMode":false,"predictionEnabled":true,"discreetNotifications":true,"sensitiveCategoryEncryption":false,"typicalCycleLength":28,"typicalPeriodLength":null,"lutealPhaseLength":14,"secondarySymptom":"MUCUS","updatedAt":"2026-12-20T08:00:00.000Z"}"#
private let symptom = #"{"key":"custom:warm","label":"Warm hands","icon":null,"isActive":true,"custom":true}"#

private func tell(_ row: MoodEntry) {
    say(row.id, row.mood.rawValue, row.tags.joined(separator: ","), row.tagKeys.joined(separator: ","), wire(row.recordedAt), row.note ?? "-", row.ratedFactors.count, row.droppedKeys.count)
}

func wellbeingFlows() async {
    await moodFlows()
    await mentalHealthFlows()
    await cycleFlows()
}

private func moodFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/mood-entries"): sent(#"{"entries":[\#(mood)],"meta":{"total":41,"limit":25,"offset":25}}"#)
        case ("GET", "/api/mood/analytics"):
            sent(#"{"entries":[{"date":"2026-12-22","score":3.5,"samples":2}],"summary":{"slope7":{"slope":0.1,"direction":"up"},"slope30":{"slope":-0.02,"direction":"down"},"avg30LastMonth":3.1,"avg30LastYear":null}}"#)
        case ("GET", "/api/mood/insights"):
            sent(#"{"tagInfluence":{"flat":[],"structured":[{"tag":"happy","labelKey":"mood.tag.happy","categoryKey":"feelings","icon":"Smile","withDays":12,"withoutDays":20,"withAvg":4.1,"withoutAvg":3.2,"delta":0.9,"pValue":0.01,"confidence":"high"}]},"betterDays":[],"factorCrosstab":[],"stability":{"score":78,"stdDev":0.6,"band":"steady","days":30},"stabilityWindowDays":30,"patterns":[{"id":"weekend","kind":"weekend","strength":"moderate","direction":"higher","values":{"subject":4.0,"comparison":3.4,"delta":0.6},"sampleSize":{"subject":8,"comparison":22}}]}"#)
        case ("GET", "/api/mood/tags"): sent(#"{"categories":[\#(group)]}"#)
        case ("GET", "/api/mood/tags/layout"), ("PUT", "/api/mood/tags/layout"): sent(layout)
        case ("POST", "/api/mood-entries/restore"): sent(#"{"restored":1}"#)
        case ("DELETE", _): sent(#"{"deleted":true,"key":"custom-group","purged":false,"rehomedCount":2}"#)
        case ("POST", "/api/mood/tags/groups"), ("PATCH", "/api/mood/tags/groups/custom-group"): sent(group)
        case (_, let path) where path.hasPrefix("/api/mood/tags"): sent(tag)
        default: sent(mood)
        }
    }
    await flow("mood.read", answers: answers) { w in
        let repo = MoodRepository(api: w.api, outbox: w.outbox)
        let page = try await repo.history(query: MoodHistoryQuery(from: "2026-12-01", to: "2026-12-23", mood: .good, source: .web, limit: 25, offset: 25))
        say(page.entries.count, page.meta?.total ?? -1)
        for row in page.entries { tell(row) }
        let series = try await repo.dailySeries()
        say(series?.slope7 ?? -1, series?.slope30 ?? -1, series?.avg30LastMonth ?? -1, series?.days.count ?? -1)
        let relations = MoodRelationsRepository(api: w.api)
        let year = try await relations.fetch()
        say(year.tagInfluence.structured.count, year.stability?.score ?? -1, year.patterns?.count ?? -1)
        let month = try await relations.stability(days: 30)
        say(month.stabilityWindowDays ?? -1)
    }
    await flow("mood.write", answers: answers) { w in
        let repo = MoodRepository(api: w.api, outbox: w.outbox)
        tell(try await repo.log(score: 4, tags: ["Sport"], tagKeys: ["happy"], note: "Coffee with a friend", recordedAt: slot, localID: "local-1"))
        let patch = MoodEntryPatch(score: 2, tags: [], tagKeys: ["sad"], ratedFactors: [RatedFactorInput(key: "factor_stress", rating: 4)], recordedAt: slot, note: nil, clearsNote: true)
        tell(try await repo.replayUpdate(id: "mood-1", patch: patch, idempotencyKey: key.raw))
        try await repo.replayDelete(id: "mood-1", idempotencyKey: key.raw)
        say(try await repo.restore(ids: ["mood-1"]))
    }
    await flow("mood.tags", answers: answers) { w in
        let repo = MoodTagCatalogRepository(api: w.api)
        for category in try await repo.managementCatalog().categories { say(category.key, category.localizedLabel, category.custom, category.tags.count, category.tags.first?.usageCount ?? -1) }
        let arrangement = try await repo.layout()
        say(arrangement.groupOrder.joined(separator: ","), arrangement.placements.count, arrangement.updatedAt ?? "-")
        say(try await repo.createCustom(label: "Garden", icon: "Star", categoryKey: "custom").key)
        say(try await repo.updateCustom(key: "custom:abc", label: "Garden", icon: nil, isActive: false, categoryKey: "custom").key)
        try await repo.setCatalogueHidden(key: "happy", hidden: true)
        try await repo.deleteCustom(key: "custom:abc", purge: true)
        say(try await repo.createGroup(label: "Mine", icon: "Leaf").key)
        say(try await repo.updateGroup(key: "custom-group", label: "Mine", icon: "Leaf", isActive: nil).key)
        say(try await repo.deleteGroup(key: "custom-group").rehomedCount)
        say(try await repo.updateGroupOrder(["custom", "feelings"]).groupOrder.count)
        say(try await repo.updatePlacements(["custom": ["custom:abc"]]).placements.count)
    }
}

private func mentalHealthFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("POST", _):
            sent(#"{"assessment":\#(check),"actionThreshold":10,"crisis":{"emergencyNumber":"112","resources":[{"id":"findahelpline","contacts":["findahelpline.com"]}]}}"#)
        case (_, "/api/mental-health/assessments/check-1"): sent(#"{"id":"check-1","instrument":"PHQ9","totalScore":11,"items":[1,1,1,1,1,2,2,1,1],"itemsUnavailable":false,"source":"WEB"}"#)
        default: sent(#"{"assessments":[\#(check)]}"#)
        }
    }
    await flow("mentalHealth.checks", answers: answers) { w in
        let repo = MentalHealthRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.history() { say(row.id, row.instrument.rawValue, row.totalScore, row.severityBand, row.item9Flagged, row.takenAt) }
        say(try await repo.history(instrument: .phq9, limit: 200).count)
        say(try await repo.assessment(id: "check-1").items?.count ?? -1)
        let body = CreateAssessmentRequest(instrument: .phq9, items: [1, 1, 1, 1, 1, 2, 2, 1, 1], functionalDifficulty: 1, locale: "en-DE", englishOriginal: nil, source: "IOS", externalId: "00000000-0000-4000-8000-0000000000AA")
        let answer = try await repo.submit(body)
        say(answer.assessment.totalScore, answer.actionThreshold, answer.crisis?.emergencyNumber ?? "-", answer.crisis?.resources.count ?? -1)
        try await repo.replaySubmit(body, idempotencyKey: key.raw)
    }
}

private func cycleFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/cycle/calendar"):
            sent(#"{"profile":{"goal":"GENERAL_HEALTH","rawChartMode":false,"predictionEnabled":true,"cyclesObserved":4},"prediction":null,"verdict":{"state":"IN_CYCLE","dayOfCycle":12,"cycleLength":28,"phase":"FOLLICULAR","spans":[{"phase":"MENSTRUAL","fraction":0.18},{"phase":"FOLLICULAR","fraction":0.82}],"cycleStartDate":"2026-12-12","daysUntilNext":17,"fertileWindow":{"start":"2026-12-21","end":"2026-12-26","active":true}},"days":[{"date":"2026-12-22","phase":"FOLLICULAR","flow":"NONE","hasSymptoms":true,"cycleDay":11}],"projection":[{"k":2,"start":"2027-02-06","bandStart":"2027-02-03","bandEnd":"2027-02-09"}],"projectionState":"OK","meta":{"generatedAt":"2026-12-23T07:59:00.000Z"}}"#)
        case ("GET", "/api/cycle/cycles"):
            sent(#"{"cycles":[{"id":"cycle-1","startDate":"2026-12-12","endDate":null,"periodEndDate":"2026-12-16","lengthDays":null,"ovulationDate":null,"ovulationConfirmed":false,"isPredicted":false,"syncVersion":1}],"stats":{"avgLengthDays":28,"lengthVariabilityDays":1.6,"avgPeriodLengthDays":5,"regularity":"REGULAR"}}"#)
        case ("GET", "/api/cycle/insights"): sent(#"{"rows":[],"headline":null,"symptomPatterns":[{"symptomKey":"cramps","counts":{"MENSTRUAL":6,"LUTEAL":2},"total":8,"topPhase":"MENSTRUAL","topShare":0.75}],"windowDays":180,"cyclesObserved":4}"#)
        case ("GET", "/api/cycle/symptoms/custom"): sent(#"{"symptoms":[\#(symptom)]}"#)
        case (_, "/api/cycle/profile"), (_, "/api/auth/me/cycle-prefs"): sent(profile)
        case ("POST", "/api/cycle/day-logs/bulk"): sent(#"{"entries":[{"index":0,"status":"updated","id":"day-1","externalId":"cycle-manual:2026-12-22"}]}"#)
        case ("POST", "/api/cycle/period"): sent(#"{"action":"start","startDate":"2026-12-12","absorbed":null}"#)
        case ("PATCH", "/api/cycle/day-logs/day-1"): sent(day)
        case ("DELETE", "/api/cycle/all"): sent(#"{"purged":true,"dayLogs":4,"customSymptoms":1,"predictions":2,"cycles":3}"#)
        case ("DELETE", "/api/cycle/symptoms/custom/custom:warm"): sent(#"{"key":"custom:warm","purged":false}"#)
        case ("DELETE", _): sent(#"{"removedCycleId":null,"restored":[]}"#)
        case (_, let path) where path.hasPrefix("/api/cycle/symptoms/custom"): sent(symptom)
        default: sent(day)
        }
    }
    await flow("cycle.read", answers: answers) { w in
        let repo = CycleRepository(api: w.api, outbox: w.outbox)
        let calendar = try await repo.calendar(from: "2026-09-24", to: "2027-06-21", dayAnchor: "2026-12-23")
        say(calendar.days.count, calendar.verdict?.dayOfCycle ?? -1, calendar.verdict?.spans.count ?? -1, calendar.projection?.first?.k ?? -1, wire(calendar.generatedAt))
        let list = try await repo.cycles()
        say(list.cycles.first?.startDate ?? "-", list.stats?.avgLengthDays ?? -1, list.stats?.lengthVariabilityDays ?? -1)
        let person = try await repo.profile()
        say(person.goal, person.discreetNotifications, person.typicalCycleLength ?? -1, person.secondarySymptom)
        let row = try await repo.dayLog(date: "2026-12-22")
        say(row?.id ?? "-", row?.symptoms.count ?? -1, row?.basalBodyTempC ?? -1, row?.note ?? "-")
        say(try await repo.customSymptoms().first?.displayLabel ?? "-")
        say(try await repo.insights().symptomPatterns.first?.topShare ?? -1)
    }
    await flow("cycle.write", answers: answers) { w in
        let repo = CycleRepository(api: w.api, outbox: w.outbox)
        let write = CycleDayLogWrite(date: "2026-12-22", flow: .light, intermenstrualBleeding: false, basalBodyTempC: 36.52, ovulationTest: .positiveLHSurge, cervicalMucus: .eggWhite, sexualActivity: true, protectedSex: true, contraceptive: .oral, symptoms: [CycleSymptomDTO(key: "cramps", severity: 2)], note: "Slept badly", loggedAt: "2026-12-22T20:00:00Z", externalId: "cycle-manual:2026-12-22")
        say(try await repo.logDayLog(write).id)
        try await repo.replayLogDayLog(write: write, idempotencyKey: key.raw)
        let patch = CycleDayLogPatch(flow: .set(.heavy), intermenstrualBleeding: false, basalBodyTempC: .clear, temperatureExcluded: false, cervicalMucus: .clear, sexualActivity: false, protectedSex: .clear, symptoms: .set([]), note: .clear, loggedAt: "2026-12-22T20:00:00Z")
        say(try await repo.replayUpdateDayLog(id: "day-1", patch: patch, idempotencyKey: key.raw).id)
        try await repo.replayDeleteDayLog(id: "day-1", idempotencyKey: key.raw)
        try await repo.replayPeriod(request: CyclePeriodRequest(action: .start, date: "2026-12-12", loggedAt: "2026-12-12T08:00:00Z", externalId: "cycle-period:start:2026-12-12"), idempotencyKey: key.raw)
        let prefs = CyclePrefsPatch(goal: .generalHealth, rawChartMode: false, typicalCycleLength: .set(28), typicalPeriodLength: .clear, lutealPhaseLength: .set(14), predictionEnabled: true, discreetNotifications: true, sensitiveCategoryEncryption: false, secondarySymptom: .mucus)
        say(try await repo.updatePrefs(prefs).discreetNotifications)
        say(try await repo.createCustomSymptom(CycleCustomSymptomCreate(label: "Warm hands")).key)
        say(try await repo.updateCustomSymptom(key: "custom:warm", patch: CycleCustomSymptomPatch(label: "Warm hands", icon: .clear)).key)
        say(try await repo.softDeleteCustomSymptom(key: "custom:warm").purged)
        say(try await repo.purgeAll().dayLogs)
    }
}
