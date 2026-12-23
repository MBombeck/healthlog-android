import Foundation
@testable import HealthLogCore

func decoderRows() -> [(String, [Row])] {
    let row: Row = ["windowStart": "08:00", "timesOfDay": ["08:00", "x", "20:00"]]
    let medications: [Any] = [
        ["id": "1", "name": "A", "dose": "5 mg"],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": NSNull(), "startsOn": "2026-06-01", "endsOn": "2026-06-31", "note": "  \n", "unitsPerDose": 0],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [row], "startsOn": "2026-05-31T22:00:00.000Z", "endsOn": "2026-05-31T22:00:00Z", "note": " with food ", "unitsPerDose": 0.5],
        ["id": "1", "name": "A", "dose": "5 mg", "trackIntake": false, "schedules": [row], "recordedSchedules": [row], "nextDueAt": "2026-06-01T06:00:00Z", "nextDueOverdue": true],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [row, ["windowStart": "nonsense", "daysOfWeek": "i3;2,4", "resolvedUnitsPerDose": 2]], "nextDueAt": "2026-06-01T06:00:00.120Z", "nextDueOverdue": true, "autoMarkTaken": true, "remindersActive": true],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [], "asNeeded": true, "treatmentClass": "glp1", "allowedInjectionSites": ["ABDOMEN_LEFT", " upper_arm_right ", "FOREHEAD", "", "__unknown__"], "nextDueOverdue": true],
        ["id": "1", "name": "A", "dose": "5 mg", "courseStatus": "PLANNED", "endedAt": "2026-06-01T06:00:00Z", "remindersActive": true, "stockDosesRemaining": 0, "runwayDays": NSNull(), "lowStockTriggerDays": 7],
        ["id": "1", "name": "A", "dose": "5 mg", "courseStatus": "ENDED", "canEndCourse": false, "deliveryForm": "injection", "trackInjectionSites": true, "extra": [1, 2]],
        ["id": "1", "name": "A", "dose": "5 mg", "related": [["kind": "labResult", "id": "r", "label": "L"], ["kind": "spaceship", "id": "r", "label": "L"], ["kind": "encounter", "id": "", "label": "L"], 5], "ingredients": [["nutrient": "dha", "amountPerUnit": 250, "unit": "mg"], ["nutrient": "x"], NSNull()], "hasIngredients": true],
        ["id": "1", "name": "A", "dose": "5 mg", "related": "none", "ingredients": 5],
        ["id": "1", "name": "A"],
        ["id": "1", "name": "A", "dose": "5 mg", "lastTakenAt": "2026-06-31 08:00"],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [["windowEnd": "09:00"]]],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [["windowStart": "08:00", "scheduleType": "CYCLIC", "cyclicOnWeeks": 0, "rollingIntervalDays": 5]]],
        ["id": "1", "name": "A", "dose": "5 mg", "schedules": [["windowStart": "08:00", "cyclicOnWeeks": 2, "cyclicOffWeeks": -3], ["windowStart": "09:00", "rollingIntervalDays": 0, "rrule": "FREQ=SECONDLY", "daysOfWeek": "6"]]],
    ]
    let dose = "2026-10-25T00:30:00Z"
    let intakes: [Any] = [
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "pending"],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "vaporised", "takenAt": NSNull()],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "taken", "takenAt": "2026-10-25T00:45:10.500+02:00", "takenVia": 5, "syncVersion": "7", "idempotencyKey": NSNull(), "state": "taken", "takenLate": true],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "missed", "syncVersion": 7, "state": "missed", "takenLate": "yes", "dueAt": dose, "overdueSince": 5, "missedAfter": "2026-10-25T04:30:00Z"],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "pending", "state": 5, "doseState": ["state": "due", "takenLate": false, "dueAt": dose]],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "pending", "doseState": ["state": "due"]],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "pending", "syncVersion": 7.5],
        ["id": "i", "medicationId": "m", "scheduledAt": dose, "status": "pending", "snoozedUntil": "later"],
        ["id": "i", "medicationId": "m", "scheduledAt": dose],
        ["id": 5, "medicationId": "m", "scheduledAt": dose, "status": "pending"],
    ]
    let answers: [Any] = [
        ["id": "i", "medicationId": "m", "scheduledFor": dose],
        ["id": "i", "medicationId": "m", "scheduledFor": dose, "skipped": true, "slotInstant": NSNull(), "alreadyTaken": false],
        ["id": "i", "medicationId": "m", "scheduledFor": dose, "takenAt": dose, "slotInstant": dose, "alreadyTaken": true, "takenVia": "WEB", "syncVersion": 3],
        ["id": "i", "medicationId": "m", "scheduledFor": dose, "slotInstant": "soon", "alreadyTaken": 1],
        ["id": "i", "medicationId": "m", "scheduledFor": dose, "slotInstant": 5, "snoozedUntil": "2026-10-25T02:00:00Z"],
        ["id": "i", "medicationId": "m", "scheduledFor": dose, "skipped": "no"],
    ]
    let measurements: [[Any]] = [
        [["id": "s", "type": "BLOOD_PRESSURE_SYS", "value": 128, "measuredAt": dose, "source": "MANUAL"], ["id": "d", "type": "BLOOD_PRESSURE_DIA", "value": 82, "measuredAt": dose, "notes": "n", "timeZone": "Asia/Tokyo", "appleHealthMirror": true]],
        [["id": "s", "type": "BLOOD_PRESSURE_SYS", "value": 128, "measuredAt": dose, "appleHealthMirror": true], ["id": "d", "type": "BLOOD_PRESSURE_DIA", "value": 82, "measuredAt": dose, "appleHealthMirror": false], ["id": "e", "type": "BLOOD_PRESSURE_DIA", "value": 80, "measuredAt": "2026-10-25T01:30:00Z"]],
        [["id": "a", "type": "SLEEP_DURATION", "value": 443, "unit": "minutes", "measuredAt": dose, "mainAsleepMinutes": 420, "napCount": 1, "napAsleepMinutes": 23], ["id": "b", "type": "SLEEP_DURATION", "value": 7.5, "unit": "H", "measuredAt": "2026-10-24T00:30:00Z", "napCount": -1]],
        [["id": "a", "type": "SLEEP_DURATION", "value": 26640, "unit": "s", "measuredAt": dose, "mainAsleepMinutes": NSNull(), "napCount": "2"], ["id": "b", "type": "SLEEP_DURATION", "value": 420, "unit": "fortnights", "measuredAt": "2026-10-24T00:30:00Z"]],
        [["id": "a", "type": "BLOOD_GLUCOSE", "value": 5.4, "unit": "mmol / L", "measuredAt": dose, "glucoseContext": "POSTPRANDIAL"], ["id": "b", "type": "BLOOD_GLUCOSE", "value": 97, "measuredAt": "2026-10-24T00:30:00Z", "glucoseContext": "MIDNIGHT"], ["id": "c", "type": "BLOOD_GLUCOSE", "value": 97, "unit": "stone", "measuredAt": "2026-10-23T00:30:00Z", "glucoseContext": 4]],
        [["id": "day:1", "type": "WARP_FACTOR", "value": 9, "measuredAt": dose, "source": "TRICORDER", "timeZone": ""], ["id": "b", "type": "ACTIVITY_STEPS", "value": 8000, "measuredAt": "2026-10-24T00:30:00Z", "source": "APPLE_HEALTH"]],
        [["id": "a", "type": "WEIGHT", "measuredAt": dose]],
        [["id": "a", "type": "WEIGHT", "value": "72", "measuredAt": dose]],
    ]
    let point: Row = ["id": "p", "at": dose, "value": 72.5], stats: Row = ["mean": 72.5, "min": 72.5, "max": 72.5, "stdDev": 0, "count": 1]
    let seriesList: [Any] = [
        ["kind": "weight", "points": [point], "stats": stats, "unit": "kg", "direction": ["direction": "up-bad", "targetPosition": "beside", "basis": "horoscope"], "change": ["from": 73, "to": 72.5, "delta": -0.5, "sentiment": "splendid"]],
        ["kind": "oxygenSaturation", "points": [] as [Any], "stats": stats, "direction": ["direction": 5], "change": ["from": 73], "referenceLines": NSNull()],
        ["kind": "hologram", "points": [point], "stats": stats, "unit": NSNull(), "direction": "up", "referenceLines": [
            ["value": 80, "kind": "upper", "source": "personal", "appliesTo": "value", "labelKey": "k", "label": "l"], ["value": 80], ["value": 60, "kind": "sideways", "source": "oracle", "appliesTo": "all", "labelKey": "", "label": ""],
        ] as [Any]],
        ["kind": "weight", "points": [point], "stats": stats, "referenceLines": "none"],
        ["kind": "weight", "points": [["id": "p"]], "stats": stats],
        ["kind": 5, "points": [] as [Any], "stats": stats],
    ]
    let window: Row = ["rate": 90]
    let displays: [Any] = [
        ["shortDays": 7, "longDays": 30, "short": ["rate": 90, "taken": 6, "expected": 6.5, "streak": 4, "missed": 1], "long": window, "currentDose": ["targetAt": NSNull(), "takenLate": 1, "dueAt": "soon", "state": "due", "lateTakeCounts": true]],
        ["shortDays": 7, "longDays": 30, "short": window, "long": window, "currentDose": "none"],
        ["shortDays": 7, "longDays": 30, "short": window],
    ]
    let courses: [Any] = [
        ["courses": [["id": "1", "startsOn": "2026-01-01", "endsOn": "2026-02-01", "endedAt": 5, "status": "ENDED"], ["id": "2"], ["id": "3", "startsOn": "2026-03-01", "endsOn": NSNull(), "status": "PAUSED"]], "canStartCourse": "yes"],
        ["courses": 5, "canStartCourse": true], [:] as Row,
    ]
    let dates = ["2026-06-01", "2026-02-30", "2026-13-01", "2026-00-10", "2026-06-00", "2026-6-1", "2026-06-01T23:30:00Z", "2026-06-01T23:30:00-05:00", "2026-06-01T23:30:00.500-05:00", "2026-06", "", "June", "2026-06-01x", "0099-01-01"]

    return [
        ("medications", medications.map { object in
            let text = text(object)
            return ["text": text, "medication": decode(MedicationWireDTO.self, text).map { fields($0.toDomain()) }]
        }),
        ("intakes", intakes.map { rows(MedicationIntake.self, $0) }),
        ("answers", answers.map { rows(MedicationIntakeWireDTO.self, $0) }),
        ("schedules", (medications.compactMap { ($0 as? Row)?["schedules"] as? [Any] }.flatMap { $0 }).map { rows(MedicationScheduleDTO.self, $0) }),
        ("measurements", measurements.map { list in
            let text = text(list)
            return ["text": text, "measurements": decode([MeasurementWireDTO].self, text).map { MeasurementAggregator.mergeBloodPressure($0).map(fields) }]
        }),
        ("series", seriesList.map { rows(MeasurementSeries.self, $0) }),
        ("displays", displays.map { rows(ComplianceDisplay.self, $0) }),
        ("courses", courses.map { object in
            let text = text(object), list = decode(MedicationCourseList.self, text)
            return ["text": text, "courses": list?.newestFirst.map { [$0.id, $0.startDay, $0.endDay, $0.status?.rawValue ?? "none", $0.isCorrectable] as [Any?] }, "canStart": list?.canStartCourse]
        }),
        ("dates", dates.map { raw in
            let day = CalendarDate.localDay(raw, calendar: calendar("Pacific/Auckland"))
            return ["text": raw, "course": MedicationWireDTO.parseCourseDate(raw), "next": MedicationWireDTO.parseNextDueAt(raw), "anchor": ProfileDay.anchor(forKey: raw),
                    "localDay": day, "startOfDay": ProfileDay.startOfDay(forKey: raw, timeZone: zone("America/New_York")), "later": ProfileDay.key(raw, addingDays: -1)]
        }),
        ("dayKeys", ["Europe/Berlin", "America/New_York", "Pacific/Auckland", "Africa/Cairo", "America/Havana"].flatMap { name in
            ["2026-03-28T23:30:00Z", "2026-10-25T00:30:00Z", "2026-04-23T21:30:00Z", "2026-11-01T04:30:00Z", "2026-12-31T11:00:00Z"].map(instant).map { date -> Row in
                ["zone": name, "at": date, "key": ProfileDay.key(for: date, timeZone: zone(name)), "start": ProfileDay.startOfDay(for: date, timeZone: zone(name)),
                 "left": BerlinDayKey.secondsUntilNextMidnight(from: date, timeZone: zone(name)), "born": CalendarDate.birthDay(ofStored: date, accountTimeZone: zone(name), calendar: calendar("Asia/Kolkata"))]
            }
        }),
        ("units", [0.25, 0.3333, 0.33335, 0.5, 0.6667, 0.75, 1, 15, 100, 101, 1.5, 2.25, 0.8, 0, -1, 1e6, 999_999.5].map { value -> Row in
            let found = MedicationUnitsPerDose.from(decimal: value)
            return ["value": value, "decimal": found.decimalValue, "kind": String("\(found)".prefix { $0 != "(" })]
        }),
        ("sites", InjectionSite.allCases.map { site -> Row in
            ["site": site.rawValue, "server": site.serverRawValue, "parsed": InjectionSite.parse(site.serverRawValue)?.rawValue, "own": InjectionSite.parse(site.rawValue)?.rawValue]
        }),
        ("kinds", ServerMeasurementType.allCases.map { type -> Row in
            ["type": type.rawValue, "kind": type.metricKind?.rawValue, "unit": type.metricKind?.unit, "family": type.metricKind?.unitFamily.map { "\($0)" }, "event": type.metricKind?.isCategoricalEvent]
        }),
        ("pressures", [(128.0, 82.0), (127.5, 82.25), (80, 80), (70, 90), (121, 80.5)].map { sys, dia -> Row in
            let found = BPDerivedReadout.derive(systolic: sys, diastolic: dia)
            return ["systolic": sys, "diastolic": dia, "pulse": found?.pulsePressure, "mean": found?.meanArterialPressure]
        }),
        ("heights", [180, 182.88, 152.4, 0, -1, 91.3].map { cm -> Row in
            let found = UnitPreferences.feetAndInches(fromCentimetres: cm)
            return ["cm": cm, "feet": found?.feet, "inches": found?.inches]
        }),
    ]
}

/// Read, written again and compared as values; without an answer it cannot be read.
private func rows<T: Codable>(_ type: T.Type, _ object: Any) -> Row {
    let text = text(object)
    return ["text": text, "encoded": decode(type, text).map(encoded)]
}

private func fields(_ m: Medication) -> Row {
    [
        "cadences": m.schedule.entries.map { describe($0.cadence) }, "times": m.schedule.times.map(describe), "weekdays": describe(m.schedule.weekdays), "weeks": m.schedule.intervalWeeks,
        "windows": m.schedule.entries.map { describe($0.windowStart) }, "recorded": m.recordedSchedule?.times.map(describe), "startsOn": m.startsOn, "endsOn": m.endsOn, "note": m.note,
        "units": m.effectiveUnitsPerDose, "nextDueAt": m.nextDueAt, "overdue": m.hasOpenOverdueDose, "remindersActive": m.remindersActive, "tracks": m.tracksIntake,
        "injection": m.isInjection, "asksForSite": m.injectionSiteCaptureEnabled, "sites": m.allowedInjectionSites.map(\.rawValue), "courseStatus": m.courseStatus?.rawValue,
        "endsCourse": m.offersEndCourse, "stock": m.stockDosesRemaining, "runway": m.runwayDays, "related": m.related?.items.map(\.id), "ingredients": m.ingredients?.items.map(\.nutrient),
        "composition": m.expectsComposition, "silent": m.saysNoReminders, "active": m.active, "notifications": m.notificationsEnabled, "lowStock": m.lowStockTriggerDays,
    ]
}

private func fields(_ m: HealthLogCore.Measurement) -> Row {
    [
        "id": m.id, "kind": m.kind.rawValue, "at": m.recordedAt, "value": { switch m.value {
        case let .scalar(v): [v]
        case let .bloodPressure(s, d): [s, d]
        } }() as [Double],
        "note": m.note, "source": m.source.rawValue, "diastolicId": m.bloodPressureDiastolicId, "context": m.glucoseContext?.rawValue, "main": m.sleepSplit?.mainAsleepMinutes,
        "naps": m.sleepSplit?.napCount, "mirror": m.appleHealthMirror, "zone": m.timeZone, "readOnly": m.isServerDerivedReadOnly,
    ]
}
