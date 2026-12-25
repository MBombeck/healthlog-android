// What the pages of iOS 1.8.0 ask for: visits and the address book, the
// vaccines of one's own, life events, the emergency profile, the blood pressure
// week, the effect of a medication, its reminders and what is in it.
import Foundation
@testable import HealthLogCore

private let seen = #"{"id":"visit-1","occurredAt":"2026-12-20T09:30:00.000Z","status":"DONE","kind":"PROCEDURE","practitioner":{"id":"doc-a","name":"Dr. A","specialty":"DERMATOLOGY","practice":"At the market"},"reason":"Mole","outcome":"Taken off","bodySite":"Left arm","laterality":"LEFT","links":{"documents":[{"id":"doc-1","label":"Letter","date":"2026-12-20"}],"labResults":[],"conditions":[{"id":"ep-1","label":"Cold"}]},"related":[{"kind":"medication","id":"med-1","label":"Naproxen","date":"2026-12-18T00:00:00.000Z"}],"questions":[{"text":"How long?","done":false},{"text":"Again?","done":true}]}"#
private let planned = #"{"id":"visit-2","occurredAt":"2027-01-05T09:30:00.000Z","status":"PLANNED","kind":"LATER_KIND","practitioner":null,"reason":null,"outcome":null,"bodySite":null,"laterality":"LATER_SIDE"}"#
private let doctor = #"{"id":"doc-a","name":"Dr. A","specialty":"DERMATOLOGY","practice":"At the market","location":"Market 1","phone":"0100 1","note":null}"#
private let vaccine = #"{"id":"vaccine-1","name":"Travel","components":["typhoid"],"typicalSeriesDoses":2,"boosterIntervalMonths":36}"#
private let dose = #"{"id":"dose-1","occurredAt":"2026-12-01","antigenSlug":null,"vaccineName":"Travel","doseNumber":1,"seriesDoses":2,"lotNumber":"L-1","site":"LEFT_ARM","customVaccine":\#(vaccine),"customVaccineId":"vaccine-1","practitioner":null,"note":null,"lotExpiry":"2027-06-30","series":[{"antigen":"typhoid","position":1,"total":2}],"documents":[]}"#
private let life = #"{"id":"life-1","category":"WORK","startDate":"2026-05-01","endDate":null,"precision":"MONTH","title":"New job","note":"Far away"}"#
private let emergency = #"{"bloodType":"O_POS","organDonor":"YES","advanceDirective":"LATER_WORD","contacts":" Alex, 0100 ","contactsUnreadable":false,"implants":null,"implantsUnreadable":false,"note":null,"noteUnreadable":true}"#
private let week = #"{"week":{"id":"week-1","status":"active","plannedDays":7,"dayIndexToday":1,"timeZone":"Europe/Berlin","days":[{"day":"2026-12-23","dayIndex":1,"morning":{"state":"one","readings":[{"measurementId":"sys-1","at":"2026-12-23T06:30:00.000Z","systolic":128,"diastolic":82,"pulse":61,"counted":false,"reason":"day_one"}]},"evening":{"state":"upcoming","readings":[]}}],"progress":{"countedReadings":0,"plannedReadings":24},"summary":{"overall":{"systolic":null,"diastolic":null},"morning":{"systolic":null,"diastolic":null},"evening":{"systolic":null,"diastolic":null},"pulse":61,"minReadings":12,"reference":{"systolic":135,"diastolic":85,"citationId":"home"}},"nextStep":{"kind":"second_reading","slot":"morning","after":"2026-12-23T06:31:00.000Z","until":"2026-12-23T09:00:00.000Z"}}}"#
private let phases = #"{"greenValue":60,"greenMode":"MINUTES","yellowValue":50,"yellowMode":"PERCENT","orangeValue":0,"orangeMode":"LATER_MODE","redValue":240,"redMode":"MINUTES"}"#
private let effect = #"{"medicationId":"med-1","medicationName":"Lisinopril","eligible":true,"reason":null,"startsOn":"2026-09-01T00:00:00.000Z","resolution":{"tier":"class","class":"ACE"},"windowDays":180,"minWeeksPerSide":4,"markers":{"start":"2026-09-01T00:00:00.000Z","startSource":"plan","doseChanges":[{"at":"2026-10-01T00:00:00.000Z","label":"20 mg"}],"pauses":[]},"targets":[{"kind":"metric","key":"BLOOD_PRESSURE_SYS","label":"Systolic","unit":"mmHg","primary":true,"referenceBand":{"low":90,"high":130},"series":[{"t":"2026-08-20T00:00:00.000Z","value":141},{"t":"2026-10-20T00:00:00.000Z","value":128,"status":"in"}],"beforeAfter":{"present":true,"reason":null,"before":{"mean":141,"count":9,"from":"2026-06-01T00:00:00.000Z","to":"2026-09-01T00:00:00.000Z"},"after":{"mean":128,"count":12,"from":"2026-09-01T00:00:00.000Z","to":"2026-12-01T00:00:00.000Z"},"delta":{"mean":-13,"pct":-9.2}},"levelShift":null,"result":{"direction":"down","text":" Lower than before. "}}],"adherence":[{"date":"2026-12-01T00:00:00.000Z","rate":0.9}],"overrideOptions":{"metrics":[],"labs":[]}}"#
private let ingredients = #"[{"nutrient":"magnesium","amount":100,"unit":"mg"},{"nutrient":"","amount":1,"unit":"mg"}]"#
private let plan = #"{"id":"med-1","name":"Lisinopril","dose":"5 mg","active":true,"trackIntake":true,"schedules":[{"windowStart":"08:00","windowEnd":"09:00","label":"Morning","dose":"5 mg","unitsPerDose":0.5,"daysOfWeek":"i2;1,3","timesOfDay":["08:00"],"reminderGraceMinutes":60,"scheduleType":"SCHEDULED"},{"windowStart":"20:00","windowEnd":"21:00","dose":"10 mg","timesOfDay":["20:00"],"rrule":"FREQ=MONTHLY;BYMONTHDAY=1,15","scheduleType":"SCHEDULED"}]}"#
private let kept = #"{"id":"med-2","name":"Vitamin D","dose":"1","active":true,"trackIntake":false,"schedules":[],"recordedSchedules":[{"windowStart":"07:00","windowEnd":"08:00","timesOfDay":["07:00"],"rollingIntervalDays":3,"scheduleType":"SCHEDULED"}]}"#
private let symptom = #"{"id":"symptom-1","label":"Aura","icon":"Zap","sortOrder":4,"isActive":true,"code":null}"#

@MainActor
func server151Flows() async {
    await visitFlows()
    await recordFlows151()
    await medicationFlows151()
}

private func tell(_ visit: Visit) {
    say(visit.id, wire(visit.occurredAt), visit.status ?? "-", visit.kind ?? "-", visit.practitioner?.name ?? "-", visit.reason ?? "-", visit.outcome ?? "-", visit.bodySite ?? "-", visit.laterality?.rawValue ?? "-")
    say(visit.links?.documents.count ?? -1, visit.links?.conditions.first?.label ?? "-", visit.relatedIDs(.medication).joined(separator: ","), visit.questions?.map { "\($0.text):\($0.done)" }.joined(separator: ",") ?? "-")
}

private func visitFlows() async {
    await flow("visits.book", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/encounters"): sent(#"{"upcoming":[\#(planned),{"id":"broken"}],"past":[\#(seen)]}"#)
        case ("GET", "/api/encounters/suggest"): sent(#"{"kind":"many","encounters":[{"id":"visit-1","occurredAt":"2026-12-20T09:30:00.000Z","kind":"PROCEDURE","practitionerName":"Dr. A"},{"id":"broken"}]}"#)
        case ("GET", "/api/encounters/procedures"): sent(#"{"procedures":[\#(seen),{"id":"broken"}],"bodySites":[],"total":1}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case (_, let path) where path.hasSuffix("/links"): sent("{}")
        default: sent(seen)
        }
    }) { w in
        let repo = VisitsRepository(api: w.api)
        let list = try await repo.list()
        for visit in list.upcoming + list.past { tell(visit) }
        tell(try await repo.detail(id: "visit-1"))
        var body = VisitCreate(occurredAt: slot, status: "DONE")
        body.kind = "PROCEDURE"
        body.practitionerId = "doc-a"
        body.reason = "Mole"
        body.bodySite = "Left arm"
        body.laterality = .left
        body.documentIds = ["doc-1"]
        body.episodeIds = ["ep-1"]
        tell(try await repo.create(body, idempotencyKey: key))
        _ = try await repo.create(VisitCreate(occurredAt: slot, status: "PLANNED"), idempotencyKey: key)
        var patch = VisitPatch()
        patch.occurredAt = .set(now)
        patch.status = .set("CANCELLED")
        patch.practitionerId = .clear
        patch.laterality = .set(.both)
        patch.labResultIds = []
        _ = try await repo.update(id: "visit-1", patch)
        _ = try await repo.saveQuestions(id: "visit-1", VisitQuestionList.adding(" What else? ", to: [VisitQuestion(text: "How long?", done: true)]))
        try await repo.link(id: "visit-1", kind: .document, ids: ["doc-1", "doc-2"])
        try await repo.link(id: "visit-1", kind: .labResult, ids: ["lab-1"], isLinked: false)
        try await repo.link(id: "visit-1", kind: .document, ids: [])
        try await repo.delete(id: "visit-1")
        _ = try await repo.restore(id: "visit-1")
        let found = try await repo.suggestions(anchor: slot)
        say(found.candidates.map(\.id).joined(separator: ","), found.preselected ?? "-")
        say(try await repo.procedures().map(\.id).joined(separator: ","))
    }
    await flow("visits.addressBook", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/practitioners"): sent(#"[\#(doctor),{"name":"no id"},{"id":"doc-b","name":null,"practice":"North"}]"#)
        case ("GET", _): sent(#"{"practices":[{"practice":"North","location":"North 1","phone":null},{"location":"x"}],"specialties":["DERMATOLOGY"]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        default: sent(doctor)
        }
    }) { w in
        let repo = PractitionersRepository(api: w.api)
        let entries = try await repo.list()
        for row in entries { say(row.id, row.name ?? "-", row.specialty ?? "-", row.practice ?? "-", row.location ?? "-", row.phone ?? "-") }
        let known = try await repo.suggestions()
        say(known.practices.count, known.specialties.joined(separator: ","))
        var new = PractitionerDraft()
        new.name = " Dr. A "
        new.setPractice("north", known: known.practices)
        _ = try await repo.create(new.createBody()!, idempotencyKey: key)
        var alone = PractitionerDraft()
        alone.practice = "North"
        _ = try await repo.create(alone.createBody()!, idempotencyKey: key)
        var edited = PractitionerDraft(entry: entries[0])
        edited.phone = ""
        edited.note = "Behind the house"
        _ = try await repo.update(id: "doc-a", edited.patch(from: PractitionerDraft(entry: entries[0])))
        try await repo.delete(id: "doc-a")
    }
    await flow("vaccinations.own", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/vaccinations"): sent(#"{"vaccinations":[\#(dose)],"renewals":[]}"#)
        case ("GET", "/api/vaccinations/custom"): sent("[\(vaccine)]")
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        case (_, let path) where path.hasPrefix("/api/vaccinations/custom"): sent(vaccine)
        case (_, let path) where path.hasSuffix("/booster"): sent(#"{"reminder":{"id":"rem-1"},"minted":true}"#)
        default: sent(dose)
        }
    }) { w in
        let repo = VaccinationsRepository(api: w.api)
        for row in try await repo.list().vaccinations { say(row.id, row.occurredAt, row.vaccineName ?? "-", row.customVaccine?.components.joined(separator: ",") ?? "-", row.lotExpiry ?? "-", row.series.first?.position ?? -1) }
        for row in try await repo.customVaccines() { say(row.id, row.name, row.typicalSeriesDoses ?? -1, row.boosterIntervalMonths ?? -1) }
        let own = CustomVaccineWrite(name: " Travel ", components: ["typhoid", "hepatitis-a", "nothing"], typicalSeriesDoses: 2, boosterIntervalMonths: nil)!
        say(try await repo.saveCustomVaccine(id: nil, own, idempotencyKey: key).id)
        say(try await repo.saveCustomVaccine(id: "vaccine-1", own, idempotencyKey: key).id)
        try await repo.deleteCustomVaccine(id: "vaccine-1")
        var body = VaccinationCreate(occurredAt: "2026-12-01")
        body.customVaccineId = "vaccine-1"
        body.lotNumber = "L-1"
        body.site = .leftArm
        body.practitionerId = "doc-a"
        body.lotExpiry = (key: "lotExpiry", day: "2027-06-30")
        say(try await repo.create(body, idempotencyKey: key).id)
        var patch = VaccinationPatch()
        patch.antigenSlug = .clear
        patch.customVaccineId = .set("vaccine-1")
        patch.note = .set("Sore arm")
        _ = try await repo.update(id: "dose-1", patch)
        try await repo.delete(id: "dose-1")
        _ = try await repo.restore(id: "dose-1")
        try await repo.planBooster(id: "dose-1", VaccinationBoosterPlan(intervalMonths: 900, label: " Typhoid "))
    }
}

private func recordFlows151() async {
    await flow("life.events", answers: { method, path in
        switch (method, path) {
        case ("GET", "/api/life-events"): sent(#"{"events":[\#(life),{"id":"broken"}]}"#)
        case ("GET", _): sent(#"{"lanes":[{"key":"medication","status":"empty","gaps":[{"key":"noMedication"},{"other":1}]},{"key":"visits","status":"ready","gaps":[]}]}"#)
        case ("DELETE", _): sent(#"{"deleted":true}"#)
        default: sent(life)
        }
    }) { w in
        let repo = LifeEventsRepository(api: w.api)
        let events = try await repo.list()
        for event in events { say(event.id, event.category?.rawValue ?? "-", event.startDate, event.endDate ?? "-", event.precision.rawValue, event.title ?? "-", event.note ?? "-") }
        var new = LifeEventDraft(day: "2026-05-17")
        new.title = " New job "
        new.category = .work
        new.setPrecision(.month)
        new.setEnd("2026-08-20")
        try await repo.create(new.createBody()!, idempotencyKey: key)
        var edited = LifeEventDraft(events[0])
        edited.setStart("2026-04-09")
        edited.note = ""
        try await repo.update(id: "life-1", edited.patch(for: events[0])!)
        try await repo.delete(id: "life-1")
        for lane in try await repo.readiness().lanes { say(lane.key, lane.status, lane.gaps.joined(separator: ",")) }
    }
    await flow("records.emergency", answers: { _, _ in sent(emergency) }) { w in
        let repo = EmergencyProfileRepository(api: w.api)
        let profile = try await repo.profile()
        say(profile.bloodType?.rawValue ?? "-", profile.organDonor?.rawValue ?? "-", profile.advanceDirective?.rawValue ?? "-", profile.contacts.editable, profile.implants == .empty, profile.note == .unreadable)
        var draft = EmergencyProfileDraft(profile)
        draft.bloodType = nil
        draft.organDonor = .no
        draft.contacts = "  "
        draft.implants = " Pacemaker \n"
        _ = try await repo.update(draft.patch(from: profile))
    }
    await flow("bloodPressure.week", answers: { _, _ in sent(week) }) { w in
        let repo = BloodPressureWeekRepository(api: w.api)
        if let week = try await repo.current() {
            say(week.id, week.status.rawValue, week.dayIndexToday ?? -1, week.progress.countedReadings, week.progress.plannedReadings, week.summary.minReadings, week.summary.reference?.systolic ?? -1)
            for reading in week.days[0].morning.readings { say(reading.id, wire(reading.at), reading.systolic, reading.diastolic, reading.pulse ?? -1, reading.counted, reading.reason?.rawValue ?? "-") }
            say(week.nextStep?.kind ?? "-", wire(week.nextStep?.after), wire(week.nextStep?.until), week.dueStep(at: now) != nil)
        }
        _ = try await repo.start(BloodPressureWeekStart(), idempotencyKey: key)
        var tomorrow = BloodPressureWeekStart()
        tomorrow.startDay = .tomorrow
        tomorrow.morningHour = 6
        tomorrow.reminders = false
        _ = try await repo.start(tomorrow, idempotencyKey: key)
        try await repo.end(id: "week-1")
    }
    await flow("illness.symptomList", answers: { method, _ in method == "DELETE" ? sent(#"{"deleted":true}"#) : sent(symptom) }) { w in
        let repo = SymptomEventsRepository(api: w.api)
        let new = try await repo.createDefinition(SymptomDefinitionCreate(label: "Aura", icon: "Zap"))
        say(new.id, new.label ?? "-", new.icon ?? "-", new.sortOrder, new.isActive, new.isBuiltIn)
        try await repo.updateDefinition(id: "symptom-1", .between(new, label: "Flashes", icon: "Zap"))
        try await repo.updateDefinition(id: "symptom-1", SymptomDefinitionPatch(isActive: false))
        try await repo.updateDefinition(id: "symptom-1", SymptomDefinitionPatch(sortOrder: 2))
        try await repo.deleteDefinition(id: "symptom-1")
    }
    await flow("environment.weather", answers: { _, _ in sent(#"{"date":"2026-12-22","movement":null,"weather":{"temperature":{"unit":"celsius","min":-0.5,"max":6.9},"precipitation":{"unit":"mm","total":1.2},"pressureSwingHpa":3.6,"flags":{"hotNight":false,"veryPoorAir":true,"highPollen":["grass","cedar"]}}}"#) }) { w in
        let repo = MovementRepository(api: w.api)
        let day = try await repo.day(on: "2026-12-22")
        say(day.movement == nil, day.weather?.low ?? -99, day.weather?.high ?? -99, day.weather?.precipitation ?? -1, day.weather?.precipitationUnit ?? "-", day.weather?.pressureSwingHpa ?? -1)
        let flags = try await repo.weather(on: "2026-12-22")?.flags
        say(flags?.hotNight ?? true, flags?.veryPoorAir ?? false, flags?.highPollen.joined(separator: ",") ?? "-")
    }
}

private func medicationFlows151() async {
    await flow("medication.effect", answers: { method, path in
        switch (method, path) {
        case ("PUT", let path) where path.hasSuffix("/efficacy/target"): sent(#"{"ok":true}"#)
        case ("GET", "/api/insights/glp1-plateau"): sent(#"{"plateau":{"drug":"Mounjaro","doseValue":5,"doseUnit":"mg","doseSince":"2026-11-01","weightDeltaKg":-0.4,"readingsCount":21},"windowDays":28}"#)
        case (_, let path) where path.hasSuffix("/efficacy"): sent(effect)
        case ("DELETE", _): sent(#"{"reset":true}"#)
        case (_, let path) where path.hasSuffix("/phase-config"): sent(phases)
        case ("GET", "/api/nutrients/catalog"): sent(#"{"entries":[{"code":"magnesium","unit":"mg","label":"Magnesium","syncable":true,"inputUnits":[]},{"code":"x"}]}"#)
        case (_, let path) where path.hasSuffix("/ingredients"): sent(#"{"ingredients":\#(ingredients),"recompute":{"queued":true}}"#)
        default: nil
        }
    }) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        let found = await repo.efficacy(medicationID: "med-1")
        say(found?.eligible ?? false, found?.windowDays ?? -1, found?.targets.first?.key ?? "-", found?.targets.first?.beforeAfter.delta?.mean ?? 0, found?.targets.first?.series.count ?? -1, found?.markers.doseChanges.first?.label ?? "-")
        for selection in [EfficacyTargetSelection.metric("WEIGHT"), .lab("bio-1"), .clear] {
            say(try await repo.setEfficacyTarget(medicationID: "med-1", selection: selection, primary: selection == .clear ? nil : true).ok ?? false)
        }
        _ = await repo.glp1Plateau()
        let reminders = MedicationPhaseConfigRepository(api: w.api)
        var config = try await reminders.phaseConfig(medicationID: "med-1")
        for phase in MedicationReminderPhase.allCases { say(phase.rawValue, config[phase].value, config[phase].mode.rawValue, config[phase].minutes(windowMinutes: 90)) }
        config[.overdue].value = 15
        config[.overdue].mode = .percent
        _ = try await reminders.savePhaseConfig(config, medicationID: "med-1")
        try await reminders.resetPhaseConfig(medicationID: "med-1")
        let content = MedicationIngredientsRepository(api: w.api)
        say(try await content.catalog().entries.map(\.code).joined(separator: ","))
        let lines = [MedicationIngredientsRepository.Line(nutrient: "magnesium", amount: 100, unit: "mg"), .init(nutrient: "zinc", amount: 7.5, unit: "mg")]
        let stored = try await content.save(medicationID: "med-1", body: .init(ingredients: lines, source: .manual), idempotencyKey: key)
        say(stored.ingredients.items.count, stored.recomputeQueued)
        _ = try await content.save(medicationID: "med-1", body: .init(ingredients: [], source: .labelAI), idempotencyKey: key)
    }
    await flow("medication.plan", answers: { _, path in
        switch path {
        case "/api/medications/med-1/schedule-revisions": sent(#"{"revisions":[{"id":"rev-2","validFrom":"2026-10-01T06:00:00.000Z","validUntil":"2026-12-01T06:00:00.000Z","entries":[{"timesOfDay":["08:00","20:00"],"dose":"5 mg"},{"timesOfDay":[],"dose":null}]},{"id":"rev-1","validFrom":"2026-09-01T06:00:00.000Z","validUntil":"2026-10-01T06:00:00.000Z","entries":[]}]}"#)
        case "/api/medications/med-2": sent(kept)
        default: sent(plan)
        }
    }) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        for id in ["med-1", "med-2"] {
            var rows = try await repo.planRows(id: id)
            say(rows.medicationID, rows.rows.count, rows.isRecord, rows.canBeReplaced)
            let answer = try await repo.replacePlan(rows)
            say(answer.medication.id, answer.plan == rows)
            rows.rows.removeLast()
            say(rows.canBeReplaced)
        }
        for closed in try await repo.planHistory(id: "med-1").revisions {
            say(closed.id, wire(closed.validFrom), wire(closed.validUntil), closed.entries.map { "\($0.timesOfDay.joined(separator: "+")):\($0.dose ?? "-")" }.joined(separator: ","))
        }
    }
    await flow("medications.categories", answers: { method, _ in
        method == "POST"
            ? sent(#"{"key":"custom:00000000-0000-4000-8000-000000000002","label":"Travel","isActive":true}"#)
            : sent(#"{"categories":[{"key":"custom:00000000-0000-4000-8000-000000000003","label":"Eyes","isActive":true},{"key":"custom:00000000-0000-4000-8000-000000000004","label":"Old","isActive":false}]}"#)
    }) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        for own in try await repo.customCategories() { say(own.key, own.label, own.isActive) }
        let new = try await repo.createCategory(label: "Travel")
        say(new.key, new.label, new.isActive)
    }
    await flow("medications.report", answers: { _, _ in (200, #"{"data":[{"medicationId":"med-1","isApplicable":true,"compliance7":{"rate":100,"taken":7,"skipped":0,"missed":0,"totalExpected":7,"streak":7},"compliance30":{"rate":93,"taken":28,"skipped":1,"missed":1,"totalExpected":30,"streak":7},"streak":7}],"meta":{"aggregate":{"compliance7":{"rate":100,"taken":7,"skipped":0,"missed":0,"totalExpected":7,"streak":7},"compliance30":{"rate":93,"taken":28,"skipped":1,"missed":1,"totalExpected":30,"streak":7}}},"error":null}"#) }) { w in
        let repo = MedicationsRepository(api: w.api, outbox: w.outbox)
        for days in [nil, 90, 365, 12] as [Int?] {
            let report = try await repo.complianceReport(days: days)
            say(report.entries.first?.medicationId ?? "-", report.entries.first?.compliance30.rate ?? -1, report.aggregate != nil)
        }
    }
}
