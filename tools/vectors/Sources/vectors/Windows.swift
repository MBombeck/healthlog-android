import Foundation
@testable import HealthLogCore

func windowRows() -> [(String, [Row])] {
    func row(_ fields: Row) -> Row { (["windowStart": "08:00"] as Row).merging(fields) { $1 } }
    let medications: [(String, Row)] = [
        ("twice a day", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["08:00", "20:00"]])], "todayEventCount": 0]),
        ("twice a day, one taken", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["08:00", "20:00"]])], "todayEventCount": 1, "lastTakenAt": "2026-03-29T06:10:00Z"]),
        ("past midnight", ["schedules": [row(["rrule": "FREQ=WEEKLY;BYDAY=SA", "timesOfDay": ["23:00"], "doseWindows": [["timeOfDay": "23:00", "start": "23:00", "end": "02:00"]]])]]),
        ("window without times", ["schedules": [row(["daysOfWeek": "0", "windowStart": "06:00", "windowEnd": "10:00"])]]),
        ("window of no length", ["schedules": [row(["daysOfWeek": "", "windowStart": "21:00", "windowEnd": "21:00"])], "nextDueAt": "2026-03-29T19:00:00Z"]),
        ("grace", ["schedules": [row(["daysOfWeek": "", "windowStart": "22:30", "reminderGraceMinutes": 180])]]),
        ("rolling, server is ahead", ["schedules": [row(["rollingIntervalDays": 7])], "nextDueAt": "2026-04-02T06:00:00Z"]),
        ("rolling, server says overdue", ["schedules": [row(["rollingIntervalDays": 7])], "nextDueAt": "2026-03-28T06:00:00Z", "nextDueOverdue": true]),
        ("created today", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["02:30", "12:00"]])], "createdAt": "2026-03-29T10:30:00Z"]),
        ("paused", ["schedules": [row(["rrule": "FREQ=DAILY"])], "active": false]),
    ]
    var rows: [Row] = []
    for (name, fields) in medications {
        let (text, medication) = medication(fields)
        for zoneName in ["Europe/Berlin", "America/New_York", "Pacific/Auckland"] {
            for step in 0 ..< 18 {
                let now = instant("2026-03-28T21:20:00Z").addingTimeInterval(Double(step) * 97 * 60)
                rows.append([
                    "name": name, "medication": text, "zone": zoneName, "now": now,
                    "status": MedicationWindowStatus.reduce(medication: medication, now: now, timeZone: zone(zoneName)).map { "\($0)" },
                    // An operator with half an hour and an hour and a half.
                    "strict": MedicationWindowStatus.reduce(medication: medication, now: now, timeZone: zone(zoneName), thresholds: MedicationReminderThresholds(lateMinutes: 30, missedMinutes: 90)).map { "\($0)" },
                    "fallback": MedicationWindowStatus.serverOverdueFallback(medication: medication, now: now).map { "\($0)" },
                ])
            }
        }
    }

    var phases: [Row] = []
    let due = instant("2026-10-25T00:00:00Z"), overdue = instant("2026-10-25T02:00:00Z"), missed = instant("2026-10-25T06:00:00Z")
    for (d, o, m) in [(due, overdue, missed), (nil, overdue, nil), (due, nil, missed), (nil, nil, nil)] as [(Date?, Date?, Date?)] {
        for now in [due.addingTimeInterval(-1), due, overdue, missed.addingTimeInterval(-0.001), missed] {
            let state = ServerDoseState(state: "due", dueAt: d, overdueSince: o, missedAfter: m)
            phases.append(["dueAt": d, "overdueSince": o, "missedAfter": m, "now": now, "phase": state.phase(at: now).map { "\($0)" }])
        }
    }
    var looks: [Row] = []
    for wire in ["upcoming", "PENDING", "due", "overdue", "taken", "skipped", "missed", "lost", ""] {
        for late in [false, true] {
            let look = MedicationDoseLook(wire: wire, takenLate: late, lateInWindow: late)
            looks.append(["wire": wire, "late": late, "phase": look?.phase.rawValue, "glyph": look?.glyph.systemName, "tone": look?.tone.rawValue, "title": look?.title, "open": look?.phase.isOpen])
        }
    }
    return [("status", rows), ("phases", phases), ("looks", looks)]
}

func slotRows() -> [(String, [Row])] {
    var attributions: [Row] = []
    let sets = [["08:00", "20:00"], ["02:30"], ["00:00", "23:45", "12:00"], []]
    for (zoneName, day) in [("Europe/Berlin", "2026-03-29"), ("Europe/Berlin", "2026-10-25"), ("America/New_York", "2026-11-01"), ("Africa/Cairo", "2026-04-24")] {
        let start = CalendarDate.localDay(day, calendar: calendar(zoneName))!.addingTimeInterval(-13 * 3600)
        for times in sets {
            for step in 0 ..< 6 {
                let takenAt = start.addingTimeInterval(Double(step) * 5 * 3600 + 17 * 60)
                for (skipped, near) in [(false, true), (false, false), (true, true)] {
                    let slots = times.compactMap(TimeOfDay.parse)
                    let found = IntakeSlotAttribution.resolve(takenAt: takenAt, times: slots, skipped: skipped, countNear: near, calendar: calendar(zoneName))
                    attributions.append([
                        "zone": zoneName, "times": times, "takenAt": takenAt, "skipped": skipped, "countNear": near,
                        "counted": found.countedSlot?.instant, "near": found.nearSlot?.instant, "gap": (found.countedSlot ?? found.nearSlot)?.gapMinutes,
                        "scheduledFor": found.scheduledFor, "forceSlotInstant": found.forceSlotInstant,
                        "extraDose": IntakeFormWrite(attribution: found, takenAt: takenAt, skipped: skipped, dose: " 2 mg", configuredDose: "2 mg ").extraDose,
                    ])
                }
            }
        }
    }
    let slot = instant("2026-10-25T01:00:00Z")
    var rules: [Row] = []
    for minutes in [-600, -61, -60, 0, 59, 60, 61, 359, 360, 361, 1440] {
        let takenAt = slot.addingTimeInterval(-Double(minutes) * 60)
        for (skipped, extra) in [(false, false), (false, true), (true, false)] {
            let fields = DoseTakeRule.singleRouteFields(scheduledFor: slot, forceSlotInstant: nil, takenAt: takenAt, skipped: skipped, extraDose: extra)
            rules.append([
                "slot": slot, "takenAt": takenAt, "skipped": skipped, "extra": extra,
                "binding": "\(DoseTakeRule.binding(slot: slot, takenAt: takenAt))",
                "scheduledFor": fields.scheduledFor, "forceSlotInstant": fields.forceSlotInstant, "extraDose": fields.extraDose,
                "bulk": { switch BulkAheadSlotPolicy.current.route(slot: slot, takenAt: takenAt, callerPin: nil) {
                case let .bulk(pin): pin == nil ? "bulk" : "pinned"
                case .singleRouteExtraDose: "single"
                } }(),
            ])
        }
    }
    return [("attributions", attributions), ("rules", rules)]
}

/// Random writes, pushes and lists on one ledger. After every step the row says what the ledger answers.
func ledgerRows() -> [(String, [Row])] {
    var dice = Dice(state: 20_261_223)
    let base = instant("2026-10-24T20:00:00Z")
    var scripts: [Row] = []
    for number in 0 ..< 40 {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("ledger-\(UUID().uuidString)/resolved.json")
        try! FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: url.deletingLastPathComponent()) }
        let ledger = ResolvedDoseLedger(url: url)
        var now = base
        var steps: [Row] = []
        for index in 0 ..< 10 {
            now += Double(dice.pick([1, 40, 600, 7200, 50000]))
            let id = dice.pick(["a", "a", "b"])
            let slot = base.addingTimeInterval(Double(dice.pick([0, 0, 120, 300, 301, 3600])))
            var step: Row = ["now": now, "medicationId": id, "slotAt": slot]
            switch dice.roll(8) {
            case 0, 1, 2, 3:
                let outcome = dice.pick([MedicationIntakeOutcome.taken, .taken, .skipped, .reopened])
                let own = dice.roll(3) == 0
                let asOf: Date? = own || dice.roll(4) == 0 ? nil : now.addingTimeInterval(-Double(dice.pick([0, 1, 30, 9000])) + 0.25)
                let dose = ResolvedDose(
                    medicationId: id, slotAt: slot, recordedAt: now, intakeId: "\(number)-\(index)", outcome: outcome,
                    origin: own ? ResolvedDose.ownWriteOrigin : nil, writeKey: own ? "w\(dice.roll(3))" : nil, awaitsUpload: own ? true : nil, asOf: asOf
                )
                let answer = ledger.record(dose, now: now)
                step.merge(["op": "record", "intakeId": dose.intakeId, "outcome": outcome.rawValue, "own": own, "writeKey": dose.writeKey, "asOf": asOf,
                            "answer": { switch answer {
                            case .recorded: "recorded"
                            case .knownToList: "knownToList"
                            case let .superseded(by): "superseded \(by.intakeId!)"
                            } }(), "leavesOpen": answer.leavesSlotOpen(dose)]) { $1 }
            case 4:
                let key = "w\(dice.roll(3))", landed = dice.roll(2) == 0
                step.merge(["op": "settle", "writeKey": key, "landed": landed, "answer": ledger.settleOwnWrite(writeKey: key, landed: landed, now: now)]) { $1 }
            case 5:
                let listAsOf: Date? = dice.roll(3) == 0 ? nil : now.addingTimeInterval(-Double(dice.pick([0, 2, 5000])) + 0.5)
                let before = now.addingTimeInterval(-Double(dice.pick([0, 100])))
                step.merge(["op": "prune", "before": before, "listAsOf": listAsOf, "answer": ledger.prune(recordedBefore: before, listAsOf: listAsOf)]) { $1 }
            case 6:
                ledger.forgetSlot(medicationId: id, slotAt: slot)
                step["op"] = "forget"
            default:
                ledger.removeOwnWrites(medicationId: id, slotAt: slot)
                step["op"] = "removeOwn"
            }
            step["read"] = ledger.read().map(\.intakeId)
            step["reopenings"] = ledger.reopenings().map(\.intakeId)
            step["stands"] = ledger.listAsOf
            step["contains"] = ledger.contains(medicationId: id, slotAt: slot, recordedAfter: now.addingTimeInterval(-60), listAsOf: ledger.listAsOf)
            steps.append(step)
        }
        scripts.append(["script": number, "steps": steps])
    }
    let pushes: [[String: Any]] = [
        ["eventType": "MEDICATION_INTAKE_RECORDED", "medicationId": "m", "slotInstant": "2026-10-25T00:30:00.000Z", "outcome": "TAKEN", "takenAt": "2026-10-25T00:31:02Z", "takenVia": "WEB", "intakeId": "i", "asOf": "2026-10-25T00:31:02.345Z"],
        ["eventType": "MEDICATION_INTAKE_RECORDED", "medicationId": "m", "slotInstant": "2026-10-25T00:30:00+02:00", "outcome": "reopened", "takenAt": "2026-10-25T00:31:02Z", "takenVia": "WEB"],
        ["eventType": "MEDICATION_INTAKE_RECORDED", "medicationId": "", "slotInstant": "2026-10-25T00:30:00Z", "outcome": "taken"],
        ["eventType": "MEDICATION_INTAKE_RECORDED", "medicationId": "m", "slotInstant": "yesterday", "outcome": "taken"],
        ["eventType": "MEDICATION_INTAKE_RECORDED", "medicationId": "m", "slotInstant": "2026-10-25T00:30:00Z", "outcome": "eaten"],
        ["eventType": "OTHER", "medicationId": "m", "slotInstant": "2026-10-25T00:30:00Z", "outcome": "taken"],
    ]
    return [("scripts", scripts), ("pushes", pushes.map { push in
        let dose = MedicationIntakeRecordedPush.parse(userInfo: push, now: base)
        return ["push": push, "slotAt": dose?.slotAt, "takenAt": dose?.takenAt, "source": dose?.source, "outcome": dose?.outcome?.rawValue, "asOf": dose?.asOf, "intakeId": dose?.intakeId]
    })]
}
