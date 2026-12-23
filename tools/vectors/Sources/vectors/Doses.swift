import Foundation
@testable import HealthLogCore

/// The days around both changes of the clocks. Cairo skips midnight itself,
/// Havana has it twice, Lord Howe moves by half an hour, Kolkata by nothing.
private let transitions: [(zone: String, around: [String])] = [
    ("Europe/Berlin", ["2026-03-29", "2026-10-25"]),
    ("America/New_York", ["2026-03-08", "2026-11-01"]),
    ("Pacific/Auckland", ["2026-04-05", "2026-09-27"]),
    ("Australia/Lord_Howe", ["2026-04-05", "2026-10-04"]),
    ("Africa/Cairo", ["2026-04-24", "2026-10-30"]),
    ("America/Havana", ["2026-03-08", "2026-11-01"]),
    ("Asia/Kolkata", ["2026-03-29", "2026-12-31"]),
    ("UTC", ["2026-02-28", "2028-02-29"]),
]

private func schedule(_ fields: Row) -> Row {
    ["schedules": [(["windowStart": "08:00", "windowEnd": "08:00", "scheduleType": "SCHEDULED"] as Row).merging(fields) { $1 }]]
}

private let plans: [(String, Row)] = [
    ("daily", schedule(["rrule": "FREQ=DAILY", "timesOfDay": ["20:00", "08:00"]])),
    ("daily in the gap", schedule(["rrule": "FREQ=DAILY", "timesOfDay": ["02:30", "00:00", "23:59"], "reminderGraceMinutes": 90])),
    ("weekdays", schedule(["rrule": "FREQ=WEEKLY;BYDAY=SU,WE", "timesOfDay": ["01:15"], "windowStart": "22:00", "windowEnd": "02:00"])),
    ("every 2 weeks", schedule(["rrule": "FREQ=WEEKLY;INTERVAL=2;BYDAY=SU,MO"])),
    ("monthly 29", schedule(["rrule": "FREQ=MONTHLY;BYMONTHDAY=29"])),
    ("monthly 31", schedule(["rrule": "FREQ=MONTHLY;BYMONTHDAY=31"])),
    ("every 2 months", schedule(["rrule": "FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=1"])),
    ("yearly", schedule(["rrule": "RRULE:FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29"])),
    ("legacy every 2 weeks", schedule(["daysOfWeek": "i2;0,3"])),
    ("legacy days", schedule(["daysOfWeek": "1,5,6", "windowEnd": "09:45"])),
    ("legacy without days", schedule([:])),
    ("unknown tag", schedule(["scheduleType": "LUNAR", "rrule": "FREQ=DAILY"])),
    ("as needed", schedule(["scheduleType": "PRN", "rrule": "FREQ=DAILY"])),
    ("cyclic", schedule(["scheduleType": "CYCLIC", "cyclicOnWeeks": 1, "cyclicOffWeeks": 1])),
    ("once", schedule([:]).merging(["oneShot": true]) { $1 }),
]

func doseRows() -> [(String, [Row])] {
    var occurrences: [Row] = []
    func add(_ name: String, _ fields: Row, zone name2: String, from: Date, to: Date) {
        let (text, medication) = medication(fields)
        let entry = medication.schedule.entries[0]
        let context = MedicationRecurrenceEngine.Context(medication: medication, timeZone: zone(name2), now: from)
        let found = MedicationRecurrenceEngine.occurrences(in: from ... to, entry: entry, context: context)
        let next = MedicationRecurrenceEngine.nextOccurrence(after: from, entry: entry, context: context)
        occurrences.append([
            "plan": name, "medication": text, "zone": name2, "from": from, "to": to,
            "occurrences": found.map { [$0.at, $0.graceUntil, describe($0.timeOfDay)] as [Any] },
            "next": next?.at,
            "firesOn": MedicationRecurrenceEngine.firesOn(day: from, entry: entry, context: context),
            "expected": medication.schedule.expectedDoses(from: from, to: to, context: context),
            "expectedByWeek": medication.schedule.expectedDoses(from: from, to: to, calendar: calendar(name2)),
            "repeats": MedicationRecurrenceEngine.repeatingRuleFits(context: context, now: from, endHorizon: 7 * 86400),
        ])
    }

    for (zoneName, days) in transitions {
        for day in days {
            let change = calendar(zoneName).date(byAdding: .hour, value: 5, to: CalendarDate.localDay(day, calendar: calendar(zoneName))!)!
            let from = change.addingTimeInterval(-4 * 86400), to = change.addingTimeInterval(4 * 86400)
            for (name, plan) in plans {
                let start: Row = name == "once" ? ["startsOn": day] : ["startsOn": "2026-01-14"]
                add(name, plan.merging(start) { $1 }, zone: zoneName, from: from, to: to)
            }
            // Counted from a dose late on the evening before the change.
            let late = change.addingTimeInterval(-19 * 3600)
            for days in [1, 3] {
                add("rolling \(days)", schedule(["rollingIntervalDays": days, "timesOfDay": ["02:30"]])
                    .merging(["lastTakenAt": ISO8601DateFormatter.plain.string(from: late)]) { $1 }, zone: zoneName, from: from, to: to)
            }
            // The course begins and ends inside the days asked for.
            add("bounded", schedule(["rrule": "FREQ=DAILY", "timesOfDay": ["00:30", "21:00"]])
                .merging(["startsOn": day, "endsOn": day]) { $1 }, zone: zoneName, from: from, to: to)
        }
    }

    let berlin = "Europe/Berlin", new = instant("2026-06-10T10:00:00Z"), month = instant("2026-07-10T10:00:00Z")
    add("rolling, first dose", schedule(["rollingIntervalDays": 7]).merging(["startsOn": "2026-06-12"]) { $1 }, zone: berlin, from: new, to: month)
    add("rolling, no start", schedule(["rollingIntervalDays": 7]).merging(["createdAt": "2026-06-11T22:30:00Z"]) { $1 }, zone: berlin, from: new, to: month)
    add("server's next", schedule(["rollingIntervalDays": 7]).merging(["nextDueAt": "2026-06-20T06:15:00.250Z"]) { $1 }, zone: berlin, from: new, to: month)
    add("server's next after the end", schedule(["rrule": "FREQ=MONTHLY;BYMONTHDAY=1"])
        .merging(["nextDueAt": "2026-08-01T06:15:00Z", "endsOn": "2026-07-20"]) { $1 }, zone: berlin, from: new, to: month)
    add("server's next for a daily plan", schedule(["rrule": "FREQ=DAILY"]).merging(["nextDueAt": "2026-06-20T06:15:00Z"]) { $1 }, zone: berlin, from: new, to: month)
    add("cyclic 3 and 1", schedule(["scheduleType": "CYCLIC", "cyclicOnWeeks": 3, "cyclicOffWeeks": 1])
        .merging(["startsOn": "2026-06-03"]) { $1 }, zone: berlin, from: new, to: month)
    add("cyclic without a week off", schedule(["scheduleType": "CYCLIC", "cyclicOnWeeks": 2]).merging(["startsOn": "2026-06-20"]) { $1 }, zone: berlin, from: new, to: month)
    add("monthly 31 over months", schedule(["rrule": "FREQ=MONTHLY;BYMONTHDAY=31"]), zone: berlin, from: new, to: instant("2027-01-05T00:00:00Z"))
    add("leap day", schedule(["rrule": "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29"]).merging(["startsOn": "2025-01-01"]) { $1 }, zone: berlin, from: new, to: month)

    let rules = [
        "FREQ=DAILY", "RRULE:FREQ=DAILY;INTERVAL=2", " FREQ=WEEKLY ", "FREQ=WEEKLY;BYDAY=mo,FR,XX", "FREQ=WEEKLY;INTERVAL=3", "FREQ=WEEKLY;INTERVAL=60;BYDAY=SA",
        "FREQ=MONTHLY", "FREQ=MONTHLY;BYMONTHDAY=0", "FREQ=MONTHLY;BYMONTHDAY=40", "FREQ=MONTHLY;BYMONTHDAY=5,20", "FREQ=MONTHLY;INTERVAL=2;BYMONTHDAY=-1",
        "FREQ=YEARLY;BYMONTH=13;BYMONTHDAY=9", "FREQ=YEARLY", "FREQ=HOURLY", "INTERVAL=2", "", "freq=DAILY", "FREQ=daily", "FREQ==DAILY", "FREQ=WEEKLY;BYDAY=",
        "FREQ=WEEKLY;;BYDAY=TU;", "FREQ=WEEKLY;INTERVAL=x;BYDAY=TU", "FREQ=WEEKLY;INTERVAL=1;BYDAY=SU,SA,MO;COUNT=5",
    ].map { rule -> Row in
        let cadence = RRULE.parseCadence(rule)
        return ["rule": rule, "cadence": cadence.map(describe), "encoded": cadence.flatMap(RRULE.encode), "less": cadence?.isWeeklyOrLowerFrequency]
    }
    let days = ["", "1,2,3", "3,1,1", "i2;1,2,3", "i5;1", "i0;1", "i2;", "i2", "7,8,-1,6", "i2;9,0", "a,2", " 1,2", "1;2", ",,4,"].map { value -> Row in
        let parsed = MedicationScheduleRecurrence.parse(value)
        return ["value": value, "days": parsed.daysOfWeek, "weeks": parsed.intervalWeeks]
    }
    let times = ["08:00", "8:5", "24:00", "23:59", "08:60", "08:00:00", "", "08", ":08:30", "08::30", "+8:30", "-1:00", " 8:00"].map { value -> Row in
        ["value": value, "parsed": TimeOfDay.parse(value).map(describe), "ledger": IntakeSlotAttribution.parseTime(value).map(describe)]
    }
    return [("occurrences", occurrences), ("rules", rules), ("weekdays", days), ("times", times), ("cadenceForms", cadenceFormRows())]
}

/// The picker and back: what is written, and which kind an existing plan opens on.
private func cadenceFormRows() -> [Row] {
    var rows: [Row] = []
    let now = instant("2026-02-10T23:30:00Z")
    for (name, plan) in plans + [
        ("two windows", ["schedules": [
            ["windowStart": "08:00", "timesOfDay": ["08:00"], "rrule": "FREQ=DAILY", "unitsPerDose": 0.5, "label": "A", "dose": "5 mg",
             "doseWindows": [["timeOfDay": "08:00", "start": "07:00", "end": "09:00"]]] as Row,
            ["windowStart": "20:00", "timesOfDay": ["20:00"], "rrule": "FREQ=DAILY", "resolvedUnitsPerDose": 2,
             "doseWindows": [["timeOfDay": "20:00", "start": "19:00", "end": "23:30"]]] as Row,
        ]]),
        ("no rows", ["schedules": [] as [Any]]), ("no rows, as needed", ["schedules": [] as [Any], "asNeeded": true]),
    ] {
        for zoneName in ["Europe/Berlin", "America/New_York"] {
            let (text, medication) = medication(plan)
            let calendar = calendar(zoneName)
            let (kind, sub) = MedicationCadenceLogic.infer(from: medication, now: now, calendar: calendar)
            let value = MedicationCadenceLogic.encode(kind, sub, calendar: calendar)
            let entries = medication.schedule.entries
            let times = kind == .asNeeded ? [] : entries.flatMap(\.timesOfDay)
            let units = MedicationCadenceLogic.rawSlotUnitsPerDose(from: entries)
            let written = MedicationCadenceLogic.scheduleWrite(
                value: value, times: times, graceMinutes: kind == .asNeeded ? nil : 45, calendar: calendar,
                existingDoseWindows: entries.compactMap(\.doseWindows).flatMap { $0 },
                slotUnitsPerDose: units, slotEchoes: MedicationScheduleRows.slotEchoes(from: entries)
            )
            rows.append([
                "plan": name, "medication": text, "zone": zoneName, "now": now, "kind": kind.rawValue,
                "rrule": value.rrule, "rolling": value.rollingIntervalDays, "yearly": sub.yearlyDate,
                "valid": MedicationCadenceLogic.isCadenceValid(value: value, times: times, startsOn: nil, endsOn: nil, graceMinutes: nil),
                "schedules": encoded(written.schedules), "asNeeded": written.asNeeded,
                "editable": MedicationScheduleRows.isEditableAsOne(entries), "weekly": medication.schedule.isWeeklyCadence,
                "effective": MedicationCadenceLogic.serverEffectiveUnitsPerDose(from: entries),
            ])
        }
    }
    return rows
}
