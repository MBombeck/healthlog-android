import Foundation
@testable import HealthLogCore

/// What a person does in the form for a new medication, and what the form then
/// holds and sends. A step is a name and its values.
private typealias Step = [Any]

private let moment = instant("2026-12-23T22:40:00Z")

private func ms(_ text: String) -> Int64 { milliseconds(instant(text)) }

/// The server's own list, from which the form knows whether intake can be tracked.
private let served: [String: [Row]] = [
    "none": [],
    "older": [["id": "m1", "name": "A", "dose": "1 mg"]],
    "tracking": [["id": "m1", "name": "A", "dose": "1 mg", "trackIntake": true]],
]

private func perform(_ step: Step, on form: AddMedicationForm) {
    func text(_ i: Int) -> String { step[i] as! String }
    func int(_ i: Int) -> Int { step[i] as! Int }
    func flag(_ i: Int) -> Bool { step[i] as! Bool }
    func date(_ i: Int) -> Date { Date(timeIntervalSince1970: Double(step[i] as! Int64) / 1000) }
    switch text(0) {
    case "name": form.name = text(1)
    case "dose": form.dose = text(1)
    case "pack": form.dosesPerUnitText = text(1)
    case "kind":
        let old = form.cadenceKind
        form.cadenceKind = CadenceKind(rawValue: text(1))!
        if old != form.cadenceKind { form.cadenceKindChanged(old, form.cadenceKind) }
    case "day": form.cadenceSub.weekdays = CadenceWeekdayChips.toggled(form.cadenceSub.weekdays, Weekday(rawValue: int(1))!)
    case "intervalWeeks": form.cadenceSub.intervalWeeks = int(1)
    case "dayOfMonth": form.cadenceSub.dayOfMonth = int(1)
    case "intervalMonths": form.cadenceSub.intervalMonths = int(1)
    case "rollingDays": form.cadenceSub.rollingDays = int(1)
    case "cyclicOnWeeks": form.cadenceSub.cyclicOnWeeks = int(1)
    case "cyclicOffWeeks": form.cadenceSub.cyclicOffWeeks = int(1)
    case "yearly": form.cadenceSub.yearlyDate = date(1)
    case "start":
        let old = form.startsOn
        form.startsOn = CourseWindowRow.normalized(date(1))
        if old != form.startsOn { form.startsOnChanged(form.startsOn) }
    case "end": form.endsOn = CourseWindowRow.normalized(date(1))
    case "noEnd": form.setNoEnd(flag(1))
    case "addTime":
        if form.times.count < MedicationCadenceLogic.maxTimes(for: form.cadenceKind) { form.times.append(ScheduleTimeRow(time: TimeOfDay(hour: 12, minute: 0))) }
    case "removeTime":
        if form.times.count > 1, int(1) < form.times.count { let id = form.times[int(1)].id; form.times.removeAll { $0.id == id } }
    case "time": if int(1) < form.times.count { form.times[int(1)].time = TimeOfDay(hour: int(2), minute: int(3)) }
    case "grace": form.graceEnabled = flag(1)
    case "graceMinutes": form.graceMinutes = int(1)
    case "delivery": form.deliveryForm = MedicationDeliveryFormOption(rawValue: text(1))!
    case "sites": form.trackInjectionSites = flag(1)
    case "site": form.setAllowed(flag(2), site: InjectionSite(rawValue: text(1))!)
    case "category": form.category = MedicationCategoryPick(MedicationCategoryOption(rawValue: text(1))!)
    case "class": form.treatmentClass = MedicationTreatmentClassOption(rawValue: text(1))!
    case "units": form.unitsPerDose = MedicationUnitsPerDose.from(decimal: step[1] as! Double)
    case "notify": form.notificationsEnabled = flag(1)
    case "track": form.trackIntake = flag(1)
    case "save": _ = form.save()
    default: fatalError("no step \(step)")
    }
}

private func row(_ name: String, _ steps: [Step], device: String = "Europe/Berlin", account: String = "Europe/Berlin", list: String = "tracking") -> Row {
    NSTimeZone.default = zone(device)
    defer { NSTimeZone.default = zone("UTC") }
    heldNow = moment
    heldZone = zone(account)
    let form = AddMedicationForm()
    form.cadenceSub = .makeDefault(now: moment)
    form.store.medications = served[list]!.map { medication($0).medication }
    form.baseline = form.formFingerprint
    for step in steps { perform(step, on: form) }
    let valid = form.isValid, dirty = form.isDirty
    let saved = form.save()
    return [
        "name": name, "steps": steps, "device": device, "account": account, "served": text(served[list]!), "now": moment,
        "valid": valid, "dirty": dirty, "saved": saved, "times": form.times.map { describe($0.time) },
        "startsOn": form.startsOn, "endsOn": form.endsOn, "grace": form.graceEnabled, "sites": form.allowedInjectionSites.map(\.rawValue).sorted(),
        "bodies": form.store.bodies.map(encoded),
    ]
}

func formRows() -> [(String, [Row])] {
    let filled: [Step] = [["name", " Ozempic\n"], ["dose", "1.0 mg "]]
    var rows: [Row] = [
        row("untouched", []), row("only a name", [["name", "Ozempic"]]), row("blank", [["name", " \n"], ["dose", "\t"]]), row("filled", filled),
        row("100 characters", [["name", String(repeating: "ä", count: 100)], ["dose", String(repeating: "1", count: 50)]]),
        row("101 characters", [["name", String(repeating: "X", count: 101)], ["dose", "1"]]),
        row("51 characters of dose", [["name", "X"], ["dose", String(repeating: "1", count: 51)]]),
        row("100 families", [["name", String(repeating: "👨‍👩‍👧", count: 100)], ["dose", "1"]]),
        row("typed and taken back", filled + [["name", ""], ["dose", ""]]),
        row("kind there and back", filled + [["kind", "cyclic"], ["kind", "daily"]]),
        row("as needed drops times and grace", filled + [["addTime"], ["grace", true], ["kind", "asNeeded"]]),
        row("back from as needed has no time", filled + [["kind", "asNeeded"], ["kind", "daily"]]),
        row("a time after as needed", filled + [["kind", "asNeeded"], ["kind", "daily"], ["addTime"]]),
        row("rolling keeps one time", filled + [["time", 0, 21, 5], ["addTime"], ["addTime"], ["kind", "rolling"], ["addTime"]]),
        row("nine times", filled + Array(repeating: ["addTime"], count: 9)),
        row("the middle time goes", filled + [["addTime"], ["addTime"], ["time", 2, 20, 0], ["removeTime", 1], ["time", 1, 21, 30]]),
        row("the last time stays", filled + [["removeTime", 0]]),
        row("the last weekday stays", filled + [["kind", "weekdays"], ["day", 1]]),
        row("every weekday", filled + [["kind", "weekdays"], ["day", 0], ["day", 2], ["day", 3], ["day", 4], ["day", 5], ["day", 6]]),
        row("days are kept for another kind", filled + [["kind", "weekdays"], ["day", 5], ["kind", "everyNWeeks"], ["intervalWeeks", 6]]),
        row("once begins today", filled + [["kind", "oneShot"]]),
        row("once on a day", filled + [["kind", "oneShot"], ["start", ms("2027-02-28T09:15:00Z")]]),
        row("once and back", filled + [["kind", "oneShot"], ["kind", "monthly"]]),
        row("once keeps a start", filled + [["start", ms("2026-11-01T12:00:00Z")], ["noEnd", false], ["kind", "oneShot"]]),
        row("end before start", filled + [["start", ms("2027-01-05T00:00:00Z")], ["end", ms("2027-01-04T23:59:00Z")]]),
        row("end on the start", filled + [["start", ms("2027-01-05T00:00:00Z")], ["end", ms("2027-01-05T23:59:00Z")]]),
        row("end without a start", filled + [["noEnd", false]]),
        row("end and none again", filled + [["noEnd", false], ["noEnd", true]]),
        row("once with a start before an end", filled + [["end", ms("2020-01-01T00:00:00Z")], ["kind", "oneShot"]]),
        row("grace", filled + [["grace", true], ["graceMinutes", 1440]]), row("grace off again", filled + [["grace", true], ["graceMinutes", 5], ["grace", false]]),
        row("one pack too many", filled + [["pack", "1001"]]), row("a pack", filled + [["pack", " 28 "]]), row("no pack", filled + [["pack", "0"]]),
        row("half a pack", filled + [["pack", "1.5"]]), row("a pack of blanks", filled + [["pack", "  "]]),
        row("sites without an injection", filled + [["delivery", "INJECTION"], ["sites", true], ["delivery", "ORAL"]]),
        row("all sites", filled + [["delivery", "INJECTION"], ["sites", true]]),
        row("one site off", filled + [["delivery", "INJECTION"], ["sites", true], ["site", "arm_left", false]]),
        row("one site off and on", filled + [["delivery", "INJECTION"], ["sites", true], ["site", "arm_left", false], ["site", "arm_left", true]]),
        row("every site off", filled + [["delivery", "INJECTION"], ["sites", true]] + InjectionSite.serverCases.map { ["site", $0.rawValue, false] }),
        row("sites off again", filled + [["delivery", "INJECTION"], ["sites", true], ["site", "thigh_left", false], ["sites", false]]),
        row("record, older server", filled + [["track", false]], list: "older"), row("record, empty list", filled + [["track", false]], list: "none"),
        row("record", filled + [["track", false]]), row("silent", filled + [["notify", false]]),
        row("saved twice", filled + [["save"]]),
        row("yearly late in the evening", filled + [["kind", "yearly"]]),
        row("yearly, device far east", filled + [["kind", "yearly"]], device: "Pacific/Kiritimati"),
        row("yearly on the leap day", filled + [["kind", "yearly"], ["yearly", ms("2028-02-29T12:00:00Z")]]),
        row("once, account far east", filled + [["kind", "oneShot"]], device: "America/Los_Angeles", account: "Pacific/Kiritimati"),
        row("once, account west", filled + [["kind", "oneShot"]], device: "Asia/Tokyo", account: "America/Los_Angeles"),
    ]
    for units in [0.25, 0.3333, 0.5, 0.6667, 0.75, 1, 1.5, 9.5, 10] { rows.append(row("units \(units)", filled + [["units", units]])) }
    for option in MedicationCategoryOption.allCases { rows.append(row("category", filled + [["category", option.rawValue]])) }
    rows.append(row("class", filled + [["class", "GLP1"], ["delivery", "OTHER"]]))
    // Every kind at both ends of each of its steppers.
    for kind in CadenceKind.allCases {
        for (weeks, day, months, days, on, off) in [(1, 1, 1, 1, 1, 0), (52, 31, 12, 365, 52, 52)] {
            rows.append(row("limits of \(kind.rawValue)", filled + [
                ["kind", kind.rawValue], ["intervalWeeks", weeks], ["dayOfMonth", day], ["intervalMonths", months], ["rollingDays", days],
                ["cyclicOnWeeks", on], ["cyclicOffWeeks", off],
            ]))
        }
    }
    var dice = Dice(state: 1223)
    let zones = ["Europe/Berlin", "America/Los_Angeles", "Pacific/Kiritimati", "Asia/Kolkata"]
    let sites = InjectionSite.serverCases.map(\.rawValue)
    for number in 0 ..< 160 {
        var steps = filled
        for _ in 0 ..< 4 + dice.roll(14) {
            let day = milliseconds(moment) + Int64(dice.roll(400) - 200) * 21_600_000
            let step: Step
            switch dice.roll(20) {
            case 0 ... 4: step = ["kind", dice.pick(CadenceKind.allCases).rawValue]
            case 5: step = ["day", dice.roll(7)]
            case 6: step = ["intervalWeeks", 1 + dice.roll(52)]
            case 7: step = ["dayOfMonth", 1 + dice.roll(31)]
            case 8: step = ["rollingDays", 1 + dice.roll(365)]
            case 9: step = ["cyclicOffWeeks", dice.roll(53)]
            case 10: step = ["yearly", day]
            case 11: step = ["start", day]
            case 12: step = ["end", day]
            case 13: step = ["noEnd", dice.roll(2) == 0]
            case 14: step = ["addTime"]
            case 15: step = ["removeTime", dice.roll(3)]
            case 16: step = ["time", dice.roll(3), dice.roll(24), dice.roll(60)]
            case 17: step = ["grace", dice.roll(2) == 0]
            case 18: step = ["delivery", dice.pick(["unspecified", "INJECTION", "INJECTION", "ORAL"])]
            default: step = dice.roll(3) == 0 ? ["sites", true] : ["site", dice.pick(sites), dice.roll(2) == 0]
            }
            steps.append(step)
        }
        rows.append(row("random \(number)", steps, device: dice.pick(zones), account: dice.pick(zones), list: dice.pick(["older", "tracking"])))
    }
    let focus: [Row] = [MedicationEditorFocus.Field?.none, .name, .dose].flatMap { current in
        [("sheetSettled", MedicationEditorFocus.Event.sheetSettled), ("submitted name", .submitted(.name)), ("submitted dose", .submitted(.dose)), ("scheduleEditorEngaged", .scheduleEditorEngaged)].map { name, event in
            ["event": name, "from": current.map { "\($0)" }, "to": MedicationEditorFocus.resolve(event, from: current).map { "\($0)" }]
        }
    }
    return [("sheets", rows), ("focus", focus)]
}
