// What the pages of the health record ask for, and what they make of the
// answers. The world of the UI tests has few of them, so they are here.
import Foundation
@testable import HealthLogCore

private let allergy = #"{"id":"allergy-1","substance":"Penicillin","category":"MEDICATION","type":"ALLERGY","severity":"later_word","status":"ACTIVE","onsetAt":"2019-05-04","reaction":"Rash","note":null,"createdAt":"2026-12-01T08:00:00.000Z","updatedAt":"2026-12-01T08:00:00.000Z"}"#
private let relative = #"{"id":"family-1","relationship":"MOTHER","condition":"Hypertension","ageAtOnset":52,"note":null,"createdAt":"2026-12-01T08:00:00.000Z","updatedAt":"2026-12-01T08:00:00.000Z"}"#
private let episode = #"{"id":"episode-1","label":"Cold","type":"INFECTION","lifecycle":"ACUTE","onsetAt":"2026-12-18T08:00:00.000Z","resolvedAt":null,"parentConditionId":null,"note":"Since the weekend","createdAt":"2026-12-18T08:00:00.000Z","updatedAt":"2026-12-18T08:00:00.000Z","related":[{"kind":"medication","id":"med-1","label":"Naproxen","date":"2026-12-18T00:00:00.000Z"},{"kind":"laterWord","id":"x"}]}"#
private let dayLog = #"{"id":"log-1","episodeId":"episode-1","date":"2026-12-22","functionalImpact":2,"feverC":38.4,"symptoms":[{"key":"cough","severity":2},{"key":"fatigue","severity":0}],"note":"Slept badly","updatedAt":"2026-12-22T20:00:00.000Z"}"#
private let occurrence = #"{"id":"event-1","definitionId":"definition-1","occurredAt":"2026-12-22T10:00:00.000Z","intensity":6,"note":"After lunch","episodeId":"episode-1","doseOffset":{"intakeId":"intake-1","title":"Naproxen 250 mg","minutes":90}}"#
private let seizureType = #"{"id":"type-1","label":"Staring spell","ilaeType":"FOCAL_IMPAIRED","usualDurationSec":90,"rescuePlan":"Give midazolam after five minutes.","rescueMedicationId":"med-9","rescueMedicationName":"Midazolam","rescueDoseAmount":7.5,"rescueDoseUnit":"mg","rescueRoute":"BUCCAL","sortOrder":0,"archived":false,"alert":{"seconds":300,"source":"t1"}}"#
private let rescue = #"{"id":"dose-1","eventId":"seizure-1","medicationId":"med-9","medicationName":"Midazolam","doseAmount":7.5,"doseUnit":"mg","route":"BUCCAL","givenAt":"2026-12-22T10:05:00.000Z","givenBy":"PARENT","effect":"STOPPED","seizureEndedAt":null,"intakeEventId":"intake-1"}"#
private let seizure = #"{"id":"seizure-1","typeProfileId":"type-1","ilaeType":null,"effectiveIlaeType":"FOCAL_IMPAIRED","onsetAt":"2026-12-22T10:00:00.000Z","onsetPrecision":"EXACT","durationSec":247,"durationSource":"TIMED","count":1,"certainty":"CONFIRMED","sleepState":"AWAKE","semiology":["STARING","LATER_WORD"],"triggers":["FEVER"],"postictal":["SLEEP"],"injuries":[],"incontinence":null,"emergency":"NONE","witnessed":true,"witnessRole":"PARENT","loggedBy":"delegate","loggedByViewer":false,"loggedByName":"A parent","note":"At the table","rescueDoses":[\#(rescue)],"flags":{"overT1":true,"prolonged":null},"createdAt":"2026-12-22T10:10:00.000Z","updatedAt":"2026-12-22T10:10:00.000Z"}"#
private let revision = #"{"id":"fact-1","kind":"SMOKING_STATUS","value":"FORMER","unreadable":false,"validFrom":"2026-01-01T00:00:00.000Z","validUntil":null,"provenance":"USER_CORRECTION","supersededByRevisionId":null,"createdAt":"2026-01-01T08:00:00.000Z"}"#
private let audit = #"{"id":"audit-1","takenAt":"2026-12-20T09:00:00.000Z","totalScore":5,"locale":"en","cutoff":{"value":4,"sex":"male","source":"BRADLEY_2007","sourceLabel":"Bradley 2007","sourceUrl":"https://example.org/audit"},"aboveCutoff":true,"validatedLocale":true}"#

private func tell(_ row: AllergyDTO) {
    say(row.id, row.substance, row.category.rawValue, row.type.rawValue, row.severity?.rawValue ?? "-", row.status.rawValue, row.onsetAt ?? "-", row.reaction ?? "-", row.note ?? "-")
}

private func tell(_ row: IllnessEpisodeDTO) {
    say(row.id, row.label, row.type.rawValue, row.lifecycle.rawValue, row.onsetAt, row.resolvedAt ?? "-", row.note ?? "-", row.isActive, row.related?.items.count ?? -1)
}

private func tell(_ row: SeizureEventDTO) {
    say(row.id, row.onsetPrecision.rawValue, row.durationSec ?? -1, row.durationSource.rawValue, row.count, row.semiology.map(\.rawValue).joined(separator: ","), row.triggers.count, row.witnessRole?.rawValue ?? "-", row.loggedBy.rawValue, row.rescueDoses.count, row.flags.overT1 ?? false, row.flags.prolonged ?? false)
}

@MainActor
func healthRecordFlows() async {
    await recordFlows()
    await illnessFlows()
    await seizureFlows()
    await lifeFlows()
    await environmentFlows()
}

private func recordFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/allergies"): sent("[\(allergy)]")
        case ("GET", "/api/family-history"): sent("[\(relative)]")
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case (_, let path) where path.hasPrefix("/api/family-history"): sent(relative)
        case (_, let path) where path.hasPrefix("/api/allergies"): sent(allergy)
        default: sent(#"{"hasDiabetes":true}"#)
        }
    }
    await flow("records.allergies", answers: answers) { w in
        let repo = AllergiesRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.list() { tell(row) }
        say(try await repo.list(includeInactive: false).count)
        tell(try await repo.get(id: "allergy-1"))
        let body = AllergyCreate(substance: "Penicillin", category: .medication, type: .allergy, severity: .severe, status: .active, onsetAt: "2019-05-04", reaction: "Rash")
        tell(try await repo.create(body))
        try await repo.replayCreate(body, idempotencyKey: key.raw)
        let patch = AllergyPatch(substance: .set("Amoxicillin"), severity: .clear, status: .set(.inactive), note: .set("Told at the surgery"))
        tell(try await repo.update(id: "allergy-1", patch))
        try await repo.replayUpdate(id: "allergy-1", patch, idempotencyKey: key.raw)
        say(try await repo.delete(id: "allergy-1"))
        try await repo.replayDelete(id: "allergy-1", idempotencyKey: key.raw)
    }
    await flow("records.family", answers: answers) { w in
        let repo = FamilyHistoryRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.list() { say(row.id, row.relationship.rawValue, row.condition, row.ageAtOnset ?? -1, row.note ?? "-") }
        let body = FamilyHistoryCreate(relationship: .mother, condition: "Hypertension", ageAtOnset: 52)
        say(try await repo.create(body).id)
        try await repo.replayCreate(body, idempotencyKey: key.raw)
        let patch = FamilyHistoryPatch(relationship: .set(.father), ageAtOnset: .clear, note: .set("Later than hers"))
        say(try await repo.update(id: "family-1", patch).id)
        try await repo.replayUpdate(id: "family-1", patch, idempotencyKey: key.raw)
        say(try await repo.delete(id: "family-1"))
        try await repo.replayDelete(id: "family-1", idempotencyKey: key.raw)
    }
    await flow("records.diabetes", answers: answers) { w in
        let repo = DiabetesRepository(api: w.api)
        say(try await repo.fetch().hasDiabetes)
        say(try await repo.update(hasDiabetes: true).hasDiabetes)
    }
}

private func illnessFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/illness/episodes"): sent("[\(episode)]")
        case ("GET", "/api/illness/episodes/episode-1/day-logs"): sent(#"{"dayLogs":[\#(dayLog)],"meta":{"total":1,"limit":200,"offset":0}}"#)
        case ("POST", "/api/illness/episodes/episode-1/day-logs"): sent(dayLog)
        case ("GET", "/api/illness/episodes/episode-1/correlation"):
            sent(#"{"status":"ok","value":{"recoveryGapDays":3.5,"gapDriverType":"RESTING_HEART_RATE","feltBetterDay":"2026-12-20","sleepContext":{"baselineMeanMinutes":440,"episodeMeanMinutes":398,"deltaMinutes":-42,"nightsCounted":4},"redFlags":[{"type":"BODY_TEMPERATURE","reason":"sustained_fever","days":4,"worstValue":39.2,"startDay":"2026-12-18"}],"preOnset":[{"type":"HRV","day":"2026-12-17","value":31,"baselineCenter":48,"deviationSd":-1.6,"direction":"below","adverse":true}],"nadir":[],"returns":[{"type":"RESTING_HEART_RATE","returnedDay":"2026-12-22","gapDays":2}]}}"#)
        case ("GET", "/api/illness/insights"):
            sent(#"{"windowDays":365,"episodeCount":4,"resolvedCount":3,"typicalRecoveryGapDays":2.5,"gapSampleSize":3,"byMonth":{"2026-12":1},"byType":{"INFECTION":4}}"#)
        case ("GET", "/api/symptoms/events"): sent(#"{"events":[\#(occurrence)],"hasMore":false}"#)
        case ("GET", "/api/symptoms/definitions"): sent(#"{"definitions":[{"id":"definition-1","label":"Headache","sortOrder":1,"isActive":true},{"id":"definition-2","label":null}]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case (_, let path) where path.hasPrefix("/api/symptoms/events"): sent(occurrence)
        default: sent(episode)
        }
    }
    await flow("illness.read", answers: answers) { w in
        let repo = IllnessRepository(api: w.api, outbox: w.outbox)
        for row in try await repo.episodes() { tell(row) }
        tell(try await repo.episode(id: "episode-1"))
        let logs = try await repo.dayLogs(episodeId: "episode-1")
        for log in logs.dayLogs { say(log.date, log.functionalImpact ?? -1, log.feverC ?? -1, log.symptoms.map { "\($0.key):\($0.severity ?? 0)" }.joined(separator: ","), log.note ?? "-") }
        _ = try? await repo.dayLog(episodeId: "episode-1", date: "2026-12-22")
        let found = try await repo.correlation(episodeId: "episode-1")
        say(found.status.rawValue, found.value?.recoveryGapDays ?? -1, found.value?.redFlags.count ?? -1, found.value?.preOnset.first?.direction.rawValue ?? "-", found.value?.returns.first?.returnedDay ?? "-")
        let year = try await repo.insights(windowDays: 365, includeRecoveryGap: true)
        say(year.episodeCount, year.resolvedCount, year.typicalRecoveryGapDays ?? -1, year.byMonth.count, year.byType.count)
        _ = try await repo.insights()
    }
    await flow("illness.write", answers: answers) { w in
        let repo = IllnessRepository(api: w.api, outbox: w.outbox)
        let body = IllnessEpisodeCreate(label: "Cold", type: .infection, lifecycle: .acute, onsetAt: "2026-12-18T08:00:00Z", note: "Since the weekend")
        tell(try await repo.createEpisode(body, clientEntityId: "new-1"))
        try await repo.replayCreateEpisode(body, idempotencyKey: key.raw)
        let patch = IllnessEpisodePatch(label: "Flu", resolvedAt: "2026-12-22T08:00:00Z")
        tell(try await repo.updateEpisode(id: "episode-1", patch))
        try await repo.replayUpdateEpisode(id: "episode-1", patch, idempotencyKey: key.raw)
        tell(try await repo.resolveEpisode(id: "episode-1"))
        try await repo.replayResolveEpisode(id: "episode-1", resolvedAt: "2026-12-22T08:00:00Z", idempotencyKey: key.raw)
        say(try await repo.deleteEpisode(id: "episode-1"))
        try await repo.replayDeleteEpisode(id: "episode-1", idempotencyKey: key.raw)
        tell(try await repo.restore(id: "episode-1"))
        try await repo.replayRestore(id: "episode-1", idempotencyKey: key.raw)
        let day = IllnessDayLogUpsert(date: "2026-12-22", feverC: 38.4, symptoms: [IllnessSymptom(key: "cough", severity: 2), IllnessSymptom(key: "fatigue")], loggedAt: "2026-12-22T20:00:00Z")
        say(try await repo.upsertDayLog(episodeId: "episode-1", day).id)
        try await repo.replayUpsertDayLog(episodeId: "episode-1", day, idempotencyKey: key.raw)
    }
    await flow("illness.symptoms", answers: answers) { w in
        let repo = SymptomEventsRepository(api: w.api)
        for row in try await repo.events(episodeId: "episode-1") { say(row.id, row.definitionId, wire(row.occurredDate), row.intensity, row.note ?? "-", row.doseOffset?.minutes ?? -1) }
        for (id, intensity) in try await repo.latestIntensities().sorted(by: { $0.key < $1.key }) { say(id, intensity) }
        for row in try await repo.definitions() { say(row.id, row.label ?? "-", row.sortOrder, row.isActive) }
        say(try await repo.create(SymptomEventCreate(definitionId: "definition-1", occurredAt: slot, intensity: 6, note: " After lunch ", episodeId: "episode-1")).id)
        say(try await repo.update(id: "event-1", SymptomEventPatch(intensity: 4, note: .clear, episodeId: .set("episode-2"))).id)
        try await repo.delete(id: "event-1")
    }
}

private func seizureFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/seizures"):
            sent(#"{"types":[\#(seizureType),{"label":"no id"}],"settings":{"rule":{"count":3,"windowHours":12},"niceRule":{"count":3,"windowHours":24}},"events":[\#(seizure)],"summary":{"from":"2026-09-24T00:00:00.000Z","days":90,"seizures":4,"suspected":1,"seizureDays":3,"streak":{"daysSinceLast":1,"lastAt":"2026-12-22T10:00:00.000Z","longestFreeDays":31},"clusters":[{"startAt":"2026-12-22T08:00:00.000Z","endAt":"2026-12-22T10:00:00.000Z","seizureCount":3,"eventIds":["seizure-1"]}],"niceClusterCount":1},"truncated":true}"#)
        case ("GET", "/api/seizures/types"): sent(#"{"types":[\#(seizureType)]}"#)
        case (_, "/api/seizures/settings"): sent(#"{"rule":{"count":3,"windowHours":12},"niceRule":{"count":3,"windowHours":24}}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case (_, let path) where path.contains("/rescue"): sent(rescue)
        case (_, let path) where path.hasPrefix("/api/seizures/types"): sent(seizureType)
        default: sent(seizure)
        }
    }
    await flow("seizures.read", answers: answers) { w in
        let repo = SeizuresRepository(api: w.api)
        let diary = try await repo.diary()
        for row in diary.events { tell(row) }
        say(diary.types.count, diary.activeTypes.first?.displayName ?? "-", diary.activeTypes.first?.alert.source.rawValue ?? "-", diary.settings.rule.count, diary.truncated)
        say(diary.summary?.seizures ?? -1, diary.summary?.streak.longestFreeDays ?? -1, diary.summary?.clusteredEventIDs.count ?? -1)
        say(try await repo.diary(from: slot, to: now).events.count)
        say(try await repo.types().count, try await repo.settings().rule.windowHours)
    }
    await flow("seizures.write", answers: answers) { w in
        let repo = SeizuresRepository(api: w.api)
        let given = SeizureRescueDoseCreate(medicationId: "med-9", doseAmount: 7.5, doseUnit: "mg", route: .buccal, givenAt: SeizureDateFormat.wire(slot), effect: .stopped)
        let timed = SeizureEventWrite(mode: .create, typeProfileId: "type-1", onsetAt: SeizureDateFormat.wire(slot), durationSec: 247, durationSource: .timed, witnessed: true, note: "  ", rescueDoses: [given])
        tell(try await repo.createEvent(timed, idempotencyKey: key))
        let edited = SeizureEventWrite(mode: .update, onsetAt: SeizureDateFormat.wire(slot), onsetPrecision: .approx, count: 700, certainty: .suspected, semiology: [.staring], note: " At the table ")
        tell(try await repo.updateEvent(id: "seizure-1", edited))
        say(try await repo.addRescueDose(eventId: "seizure-1", given, idempotencyKey: key).effect.rawValue)
        say(try await repo.updateRescueDose(eventId: "seizure-1", doseId: "dose-1", SeizureRescueDosePatch(effect: .reduced, route: .clear)).id)
        try await repo.deleteRescueDose(eventId: "seizure-1", doseId: "dose-1")
        try await repo.deleteEvent(id: "seizure-1")
        say(try await repo.createType(SeizureTypeWrite(label: " Staring spell ", ilaeType: .focalImpaired, usualDurationSec: .set(90))).id)
        say(try await repo.updateType(id: "type-1", SeizureTypeWrite(usualDurationSec: .clear, archived: true)).id)
        try await repo.deleteType(id: "type-1")
        say(try await repo.updateSettings(SeizureClusterRule(count: 40, windowHours: 12)).rule.count)
    }
}

private func lifeFlows() async {
    let answers: (String, String) -> (Int, String)? = { method, path in
        switch (method, path) {
        case ("GET", "/api/anamnesis/life-circumstances"):
            sent(#"{"sections":[{"key":"tobacco","aiSection":"SMOKING_STATUS","aiIncluded":true,"lastConfirmedAt":"2026-01-01T08:00:00.000Z","reviewDue":true,"facts":[{"id":"fact-1","kind":"SMOKING_STATUS","value":"FORMER","validFrom":"2026-01-01T00:00:00.000Z"},{"id":"fact-2","kind":"TOBACCO_DETAIL","value":{"schema":1,"products":["cigarettes"],"cigarettesPerDay":10,"startYear":2004,"quitMonth":"2021-03","secondhandSmoke":null},"validFrom":"2026-01-01T00:00:00.000Z"}]},{"key":"goals","aiSection":"HEALTH_GOALS","aiIncluded":false,"lastConfirmedAt":null,"facts":[{"id":"fact-3","kind":"HEALTH_GOALS","value":{"schema":2,"goals":["sleep"]},"validFrom":"2026-01-01T00:00:00.000Z"},{"id":"fact-4","kind":"LATER_KIND","value":"x","validFrom":"2026-01-01T00:00:00.000Z"}]},{"key":"later","aiSection":"X","aiIncluded":true,"facts":[]}],"extraAiSections":{"SHIFT_SCHEDULE":true},"derived":{"packYears":{"value":8.5,"status":"computed"},"activityMinutesPerWeek":{"value":120,"meetsWho150":false},"screeningHints":[{"id":"lung_ldct","status":"not_eligible","reasonKeys":["pack_years_below_15"],"region":"DE","sourceLabel":"G-BA","sourceUrl":"http://example.org"},{"id":"later"}]},"auditC":{"latest":\#(audit),"history":[{"id":"audit-1","takenAt":"2026-12-20T09:00:00.000Z","totalScore":5}],"offerDue":false,"instrument":{"items":[{"stem":"How often?","options":[{"value":0,"label":"Never"},{"value":4,"label":"Daily"}]},{"stem":"How many?","options":[{"value":1,"label":"One"}]},{"stem":"Six or more?","options":[{"value":2,"label":"Monthly"}]}],"locale":"en","validatedLocale":true,"standardDrink":"One small beer","attribution":"WHO"}}}"#)
        case ("GET", "/api/coach/about-me"): sent(#"{"updatedAt":"2026-12-20T08:00:00.000Z"}"#)
        case ("PATCH", "/api/anamnesis/life-circumstances/ai-sections"): sent(#"{"updatedAt":"2026-12-23T08:00:00.000Z"}"#)
        case ("GET", "/api/anamnesis/facts"): sent(#"{"current":{"SMOKING_STATUS":\#(revision),"LATER_KIND":\#(revision),"SHIFT_SCHEDULE":{"id":"half"}},"history":[\#(revision),{"id":"half"}]}"#)
        case ("DELETE", let path) where path.hasPrefix("/api/anamnesis/facts/"): sent(#"{"id":"fact-1","kind":"SMOKING_STATUS","removedAt":"2026-12-23T08:00:00.000Z"}"#)
        case ("POST", "/api/anamnesis/audit-c"): sent(#"{"result":\#(audit)}"#)
        case (_, let path) where path.hasPrefix("/api/anamnesis/facts"): sent(revision)
        default: sent("{}")
        }
    }
    await flow("life.read", answers: answers) { w in
        let repo = LifeCircumstancesRepository(api: w.api)
        let life = try await repo.load()
        for section in life.sections { say(section.key.rawValue, section.aiIncluded, section.reviewDue, wire(section.lastConfirmedAt), section.facts.count, section.facts.filter(\.isReadable).count, wire(section.validSince)) }
        say(life.shiftScheduleAIIncluded ?? false, life.derived.packYears?.value ?? -1, life.derived.activityMinutesPerWeek?.meetsWho150 ?? true, life.derived.screeningHints.count, life.derived.screeningHints.first?.sourceURL == nil)
        say(life.auditC?.latest?.totalScore ?? -1, life.auditC?.history.count ?? -1, life.auditC?.instrument?.items.count ?? -1)
        say(await repo.aiSectionsToken() ?? "-")
        let facts = try await AnamnesisRepository(api: w.api).facts()
        for kind in AnamnesisFactKind.allCases { say(kind.rawValue, facts.state(for: kind).isRecorded, facts.state(for: kind).value?.rawValue ?? "-", facts.history(for: kind).count) }
    }
    await flow("life.write", answers: answers) { w in
        let repo = LifeCircumstancesRepository(api: w.api)
        try await repo.apply(.create(kind: .smokingStatus, value: .string("NEVER"), validFrom: nil))
        let detail = LifeTobaccoDetail(products: [.cigarettes, .cigarsPipe], cigarettesPerDay: 10, startYear: nil, quitMonth: LifeYearMonth(year: 2021, month: 3), secondhandSmoke: false)
        try await repo.apply(.correct(revisionID: "fact-2", kind: .tobaccoDetail, value: .tobacco(detail), validFrom: "2026-12-01"))
        try await repo.apply(.create(kind: .activityHabit, value: .activity(LifeActivityHabit(moderateDaysPerWeek: 3, moderateMinutesPerDay: nil, sittingHoursWorkday: 7.5)), validFrom: nil))
        try await repo.apply(.create(kind: .workContext, value: .work(LifeWorkContext(situation: LifeWorkSituation.none, physicalNature: .mostlySitting, nightWork: nil, exposures: [.fumesSolvents])), validFrom: nil))
        try await repo.apply(.create(kind: .freeWeekdays, value: .freeWeekdays(LifeFreeWeekdays(days: [.sunday, .monday])), validFrom: nil))
        try await repo.apply(.create(kind: .habits, value: .habits(LifeHabits(napRegularly: true, snoringReported: nil, dietPattern: .vegan, dietSpecifics: [.lowCarb], lateMealsPerWeek: 2, fruitVegPortionsPerDay: nil, caffeineDrinksPerDay: 3, latestCaffeine: .noonTo15)), validFrom: nil))
        try await repo.apply(.create(kind: .healthGoals, value: .goals(LifeHealthGoals(goals: [.sleep, .quitSmoking])), validFrom: nil))
        try await repo.apply(.remove(revisionID: "fact-1"))
        say(try await repo.setAISections(["SMOKING_STATUS": false], baseUpdatedAt: "2026-12-20T08:00:00.000Z") ?? "-")
        _ = try await repo.setAISections(["SHIFT_SCHEDULE": true], baseUpdatedAt: nil)
        try await repo.confirm(.tobacco)
        let submission = AuditCSubmission(items: [4, 1, 2], takenAt: slot, timeZone: "Europe/Berlin", locale: "en", externalId: "00000000-0000-4000-8000-0000000000aa")
        say(try await repo.submitAuditC(submission).totalScore)
        try await repo.removeAuditC(id: "audit-1")
        let facts = AnamnesisRepository(api: w.api)
        say(try await facts.create(kind: .smokingStatus, value: .never).id)
        say(try await facts.correct(revisionId: "fact-1", kind: .smokingStatus, to: .former).isCorrection)
        say(wire(try await facts.remove(revisionId: "fact-1").removedAt))
    }
}

private func environmentFlows() async {
    let answers: (String, String) -> (Int, String)? = { _, path in
        switch path {
        case "/api/environment":
            sent(#"{"home":{"lat":51.48,"lon":7.22,"label":"Springfield","timezone":"Europe/Berlin","since":"2026-01-01T00:00:00.000Z"},"travel":[{"id":"trip-1","startDate":"2026-07-01","endDate":"2026-07-14","lat":1,"lon":2,"label":"By the sea"},"broken"],"context":{"days":180,"latestDate":"2026-12-22","latestFetchedAt":"2026-12-23T03:00:00.000Z"},"attribution":"","attributions":[" Weather data by Open-Meteo.com "," "],"lastFetchFailure":{"lastFailedAt":"2026-12-23T03:00:00.000Z","failures":0}}"#)
        case "/api/dawarich/status": sent(#"{"connected":true,"oldestDay":"2026-02-30","latestDay":"2026-12-22"}"#)
        default: sent(#"{"movement":{"distance":{"unit":"km","total":42.5,"driving":30,"train":null},"placesVisited":3,"awayFromHomeMinutes":200,"travel":{"isTravelDay":false,"countryCode":""}}}"#)
        }
    }
    await flow("environment.read", answers: answers) { w in
        let overview = try await EnvironmentRepository(api: w.api).overview()
        say(overview.home?.label ?? "-", overview.travel.count, overview.context.days, overview.attribution, overview.attributions.joined(separator: ","), overview.lastFetchFailure?.failures ?? -1)
        let repo = MovementRepository(api: w.api)
        let status = try await repo.status()
        say(status.connected, status.oldestDay ?? "-", status.latestDay ?? "-")
        let day = try await repo.movement(on: "2026-12-22")
        say(day?.distance?.total ?? -1, day?.distance?.train ?? -1, day?.placesVisited ?? -1, day?.awayFromHomeMinutes ?? -1, day?.travel?.countryCode ?? "-", day?.hasValues ?? false)
    }
}
