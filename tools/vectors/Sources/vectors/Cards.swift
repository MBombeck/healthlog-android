import Foundation
@testable import HealthLogCore

/// What a medication card and the page behind it say and do: which dose a tap
/// books, when the next one is and what it is called, what is due.
func cardRows() -> [(String, [Row])] {
    func row(_ fields: Row) -> Row { (["windowStart": "08:00"] as Row).merging(fields) { $1 } }
    let plans: [(String, Row)] = [
        ("daily", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["08:00", "20:00"]])]]),
        ("night", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["02:30", "23:30"], "doseWindows": [["timeOfDay": "23:30", "start": "22:00", "end": "01:00"]]])]]),
        ("weekly", ["schedules": [row(["rrule": "FREQ=WEEKLY;BYDAY=SU", "timesOfDay": ["09:00"]])], "startsOn": "2026-01-04"]),
        ("two rows", ["schedules": [row(["daysOfWeek": "1,2,3,4,5", "timesOfDay": ["07:00"]]), row(["daysOfWeek": "0,6", "timesOfDay": ["10:00"]])]]),
        ("rolling, ahead", ["schedules": [row(["rollingIntervalDays": 7])], "nextDueAt": "2026-10-29T07:00:00Z"]),
        ("rolling, open", ["schedules": [row(["rollingIntervalDays": 7])], "nextDueAt": "2026-10-24T07:00:00Z", "nextDueOverdue": true]),
        ("rolling, inside its window", ["schedules": [row(["rollingIntervalDays": 7])], "nextDueAt": "2026-10-24T07:00:00Z", "nextDueOverdue": false]),
        ("as needed", ["schedules": [], "asNeeded": true]),
        ("ended", ["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["08:00"]])], "endsOn": "2026-10-01"]),
        ("paused", ["schedules": [row(["rrule": "FREQ=DAILY"])], "active": false]),
        ("by itself", ["schedules": [row(["rrule": "FREQ=DAILY"])], "autoMarkTaken": true]),
        ("mirrored", ["schedules": [row(["rrule": "FREQ=DAILY"])], "externalSource": "APPLE_HEALTH"]),
        ("record", ["schedules": [row(["rrule": "FREQ=DAILY"])], "trackIntake": false]),
    ]
    // Both changes of the clocks lie in the days around these moments.
    let moments = ["2026-10-24T18:30:00Z", "2026-10-25T00:30:00Z", "2026-10-25T08:00:00Z", "2026-11-01T06:30:00Z", "2026-03-29T01:15:00Z"].map(instant)

    var next: [Row] = []
    for (name, fields) in plans {
        let (text, medication) = medication(fields)
        for zoneName in ["Europe/Berlin", "America/New_York"] {
            for now in moments {
                let own = medication.nextDueAt
                let states: [(String, ComplianceCurrentDose?)] = [
                    ("none", nil),
                    ("same slot, due", currentDose("due", own ?? now, now, from: -60, late: 60, missed: 300)),
                    ("same slot, runs over", currentDose("due", own ?? now, now, from: -300, late: -60, missed: 60)),
                    ("same slot, missed since", currentDose("overdue", own ?? now, now, from: -500, late: -300, missed: -1)),
                    ("another slot, taken", currentDose("taken", now.addingTimeInterval(9000), now, from: -60, late: 60, missed: 300)),
                ]
                for (state, dose) in states {
                    for names in [false, true] {
                        let slot = MedicationHeroSection.nextDose(medication: medication, currentDose: dose, timeZone: zone(zoneName), now: now, serverNamesDose: names)
                        next.append([
                            "name": "\(name), \(state)", "medication": text, "zone": zoneName, "now": now, "names": names,
                            "currentDose": dose.map { json(encoded($0)) },
                            "card": MedicationCard.computeNextDose(medication: medication, timeZone: zone(zoneName), now: now),
                            "window": MedicationCard.resolveWindowStatus(medication: medication, timeZone: zone(zoneName), now: now).map { "\($0)" },
                            "slot": slot,
                            "wording": slot.map { "\(MedicationHeroSection.nextWording(slot: $0, medication: medication, currentDose: dose, now: now))" },
                            "phase": dose.flatMap { MedicationHeroSection.livePhase($0, now: now) }.map(\.rawValue),
                        ])
                    }
                }
            }
        }
    }

    var booked: [Row] = []
    for (name, fields) in plans {
        let (text, medication) = medication(fields)
        for zoneName in ["Europe/Berlin", "America/New_York"] {
            for now in moments {
                for offsets in [nil, [], [-300, -20, 90]] as [[Double]?] {
                    let slots = offsets?.map { IntakeSlotAttribution.DaySlot(instant: now.addingTimeInterval($0 * 60), time: TimeOfDay(hour: 8, minute: 0)) }
                    booked.append([
                        "name": name, "medication": text, "zone": zoneName, "now": now,
                        "daySlots": slots.map { $0.map(\.instant) as [Any?] },
                        "scheduledFor": ActiveMedicationsSection.resolveAdHocScheduledFor(medication: medication, now: now, timeZone: zone(zoneName), daySlots: slots),
                    ])
                }
            }
        }
    }

    var due: [Row] = []
    for (name, fields) in plans.prefix(4) {
        let (text, medication) = medication(fields)
        for zoneName in ["Europe/Berlin", "America/New_York"] {
            for now in moments {
                for minutes in [0.0, 30, 90, 150] {
                    let slot = calendar(zoneName).date(bySettingHour: 23, minute: 30, second: 0, of: now)!.addingTimeInterval(-minutes * 60)
                    due.append([
                        "name": name, "medication": text, "zone": zoneName, "scheduledAt": slot,
                        "dueFrom": MedicationDueRule.dueFrom(scheduledAt: slot, medication: medication, calendar: calendar(zoneName)),
                    ])
                }
            }
        }
    }

    // Today's rows: every state beside every other, with and without the server's instants.
    var today: [Row] = []
    let now = instant("2026-10-25T10:00:00Z")
    let (text, twiceADay) = medication(["schedules": [row(["rrule": "FREQ=DAILY", "timesOfDay": ["08:00", "20:00"]])], "lastTakenAt": "2026-10-24T18:05:00Z"])
    let kinds: [Row] = [
        ["status": "pending"],
        ["status": "taken", "takenAt": "2026-10-25T08:10:00Z"],
        ["status": "skipped"],
        ["status": "snoozed", "snoozedUntil": "2026-10-25T10:30:00Z"],
        ["status": "pending", "state": "overdue", "dueAt": "2026-10-25T06:00:00Z", "overdueSince": "2026-10-25T08:00:00Z", "missedAfter": "2026-10-25T14:00:00Z"],
        ["status": "pending", "state": "missed", "dueAt": "2026-10-25T01:00:00Z", "overdueSince": "2026-10-25T02:00:00Z", "missedAfter": "2026-10-25T09:00:00Z"],
        ["status": "pending", "state": "upcoming", "dueAt": "2026-10-25T18:00:00Z", "overdueSince": "2026-10-25T20:00:00Z", "missedAfter": "2026-10-26T01:00:00Z", "slotInstant": "2026-10-25T19:00:00Z"],
        ["status": "taken", "takenAt": "2026-10-25T09:59:00Z", "state": "taken", "takenLate": true],
        ["status": "a word of tomorrow"],
    ]
    for (i, first) in kinds.enumerated() {
        for (j, second) in kinds.enumerated() {
            let rows = [first.merging(["id": "a", "medicationId": "m1", "scheduledAt": "2026-10-25T07:00:00Z"]) { $1 },
                        second.merging(["id": "b", "medicationId": "m1", "scheduledAt": "2026-10-25T19:00:00Z"]) { $1 },
                        ["id": "c", "medicationId": "m2", "scheduledAt": "2026-10-25T09:00:00Z", "status": "pending"]] as [Row]
            let wire = json(rows as [Any?])
            guard let intakes = decode([MedicationIntake].self, wire) else { fatalError("\(i) \(j)") }
            for hasDose in [false, true] {
                let display = hasDose ? decode(ComplianceDisplay.self, json(["shortDays": 7, "longDays": 30, "short": ["rate": 90], "long": ["rate": 90], "currentDose": ["targetAt": "2026-10-25T19:00:00Z", "state": "upcoming"]] as Row)) : nil
                let server = ActiveMedicationsSection.serverWindowStatus(medicationId: "m1", todayIntakes: intakes, now: now, enabled: true)
                today.append([
                    "medication": text, "now": now, "intakes": wire, "namesDose": hasDose,
                    "dispatch": ActiveMedicationsSection.resolveDispatchDose(medicationId: "m1", todayIntakes: intakes, now: now)?.id,
                    "lastTaken": ActiveMedicationsSection.lastTakenAt(medication: twiceADay, todayIntakes: intakes),
                    "snoozedUntil": ActiveMedicationsSection.snoozedUntil(medicationId: "m1", todayIntakes: intakes),
                    "timed": server != nil, "window": server.flatMap { $0 }.map { "\($0)" },
                    "settled": MedicationDueRule.allDosesSettled(medicationId: "m1", todayIntakes: intakes),
                    "open": MedicationDetailDoseActions.openDose(medicationId: "m1", todayIntakes: intakes, now: now)?.id,
                    "current": MedicationDetailDoseActions.currentOpenDose(medicationId: "m1", todayIntakes: intakes, complianceDisplay: display, now: now, serverNamesDose: true)?.id,
                    "looks": intakes.flatMap { dose in [true, false].map { MedicationDetailDoseActions.look(for: dose, now: now, serverState: $0).phase.rawValue } } as [Any?],
                ])
            }
        }
    }

    var offers: [Row] = []
    for (name, fields) in plans {
        let (text, medication) = medication(fields)
        for (floor, lead) in [(nil, nil), (7, nil), (7, 0), (30, 14)] as [(Int?, Int?)] {
            for offered in [false, true] {
                offers.append([
                    "name": name, "medication": text, "floor": floor, "lead": lead, "offered": offered,
                    "actions": MedicationDetailDoseActions.offersActions(medication),
                    "interval": MedicationLowStockTrigger.cadenceIntervalDays(medication.schedule.entries),
                    "trigger": MedicationLowStockTrigger.triggerDays(for: medication, floor: floor, accountLeadDays: lead, serverTriggerOffered: offered),
                ])
            }
        }
    }
    for fields: Row in [["rrule": "FREQ=MONTHLY;BYMONTHDAY=31"], ["rrule": "FREQ=MONTHLY;INTERVAL=3;BYMONTHDAY=1"], ["rrule": "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29"], ["rrule": "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH"], ["cyclicOnWeeks": 3, "cyclicOffWeeks": 1], ["daysOfWeek": "2;w:4"]] {
        let (text, medication) = medication(["schedules": [row(fields)], "reorderLeadDays": 5, "lowStockTriggerDays": 21])
        for offered in [false, true] {
            offers.append([
                "name": "rare", "medication": text, "floor": 7, "lead": 10, "offered": offered,
                "actions": MedicationDetailDoseActions.offersActions(medication),
                "interval": MedicationLowStockTrigger.cadenceIntervalDays(medication.schedule.entries),
                "trigger": MedicationLowStockTrigger.triggerDays(for: medication, floor: 7, accountLeadDays: 10, serverTriggerOffered: offered),
            ])
        }
    }

    var supply: [Row] = []
    for units in [0, 1, 29.5, 30, 41.5, 100, -1, 1e9, .infinity, nil] as [Double?] {
        for perDose in [1, 0.5, 2, 3, 0, .nan] {
            supply.append(["units": units.map { "\($0)" }, "perDose": "\(perDose)", "doses": withPoint(MedicationInventorySection.doseString(units, unitsPerDose: perDose))])
        }
    }
    var headlines: [Row] = []
    for stock in [nil, 0, 7, -3, 2_000_000_000] as [Int?] {
        for (total, expired) in [(nil, 0), (0, 0), (30, 0), (104.5, 12), (-1, -2)] as [(Double?, Double)] {
            let summary = total.map { MedicationSupplySummary(unitsRemaining: 1, unitsTotal: 1, dosesRemaining: 1, dosesTotal: $0, expiredUnits: expired) }
            headlines.append([
                "stock": stock, "total": total, "expired": expired,
                "line": withPoint("\(MedicationInventorySection.summaryLine(stockDosesRemaining: stock, summary: summary))", ", "),
                "empty": MedicationInventorySection.isEmpty(stockDosesRemaining: stock, summary: summary, itemCount: 0),
                "expiredText": MedicationInventorySection.expiredUnitsString(summary),
                "runway": MedicationInventorySection.runwayWithinThreshold(stock, threshold: 7),
                "runwayOff": MedicationInventorySection.runwayWithinThreshold(stock, threshold: nil),
            ])
        }
    }
    return [("next", next), ("booked", booked), ("due", due), ("today", today), ("offers", offers), ("supply", supply), ("headlines", headlines)]
}

/// How a language writes the number is the subject of `formats.json`; here the language of this Mac must not show.
/// `keeps` is what stays although it holds a separator: the comma between two values.
private func withPoint(_ text: String, _ keeps: String = "") -> String {
    let separator = Locale.current.decimalSeparator ?? "."
    let parts = keeps.isEmpty ? [text] : text.components(separatedBy: keeps)
    return parts.map { $0.replacingOccurrences(of: separator, with: ".") }.joined(separator: keeps)
}

/// The dose the server names, with its window in minutes around `now`.
private func currentDose(_ state: String, _ target: Date, _ now: Date, from: Double, late: Double, missed: Double) -> ComplianceCurrentDose? {
    let iso = ISO8601DateFormatter.plain
    return decode(ComplianceCurrentDose.self, json([
        "targetAt": iso.string(from: target), "state": state,
        "dueAt": iso.string(from: now.addingTimeInterval(from * 60)),
        "overdueSince": iso.string(from: now.addingTimeInterval(late * 60)),
        "missedAfter": iso.string(from: now.addingTimeInterval(missed * 60)),
    ] as Row))
}
