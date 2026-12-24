import Foundation
@testable import HealthLogCore

private let numberLanguages = ["de_DE", "de_CH", "en_US", "en_GB", "es_ES", "ko_KR", "nl_NL"]

private let recordedNumbers: [(Double, Double?)] = [
    (21.5, nil), (0.30000000000000004, nil), (5.4999999999, nil), (1234.5, nil), (0.00035, nil), (100, nil), (5.18, 5.2), (93.60000000000001, nil), (0.0555, nil), (0, nil), (-2.25, nil),
]
private let nutrientAmounts: [(Double, String)] = [(88, "mg"), (1.5, "ug"), (9.996, "mg"), (12.4, "mg"), (1234.6, "ml"), (0.004, "g"), (3, "g")]

/// What is measured and written down: numbers as they are typed and shown, the
/// level of a GLP-1 medication, targets in the unit of the account, a track.
func bodyDataRows() -> [(String, [Row])] {
    let typed = ["72,4", "72.4", "1.234,5", "1,234.5", "1.234", "1,234", "1'234.5", "0,25", ".5", "5,", "-3,2", "12 345,6", "abc", "", "1,2,3", "1.2.3", " 7,5 ", "１２", "+4", "1e3", "0.0004"]
    let parsed = numberLanguages.flatMap { name in typed.map { text -> Row in
        ["language": name, "text": text, "value": LocaleDecimalParser.parse(text, locale: Locale(identifier: name))]
    } }
    let recorded = ["de_DE", "en_US"].flatMap { name in
        recordedNumbers.map { value, printed -> Row in
            ["language": name, "value": value, "printed": printed, "text": RecordedNumber.text(value, printed: printed, locale: Locale(identifier: name))]
        }
    }
    let amounts = ["de_DE", "en_US", "nl_NL"].flatMap { name in
        nutrientAmounts.map { amount, unit -> Row in
            ["language": name, "amount": amount, "unit": unit, "text": NutrientDisplay.formatted(amount: amount, wireUnit: unit, locale: Locale(identifier: name))]
        }
    }
    let start = instant("2026-12-01T08:00:00Z")
    let doses = [0.0, 1, 2, 3].map { week -> Glp1PK.DoseEvent in
        Glp1PK.DoseEvent(takenAt: start.addingTimeInterval(week * 604_800), doseMg: 2.5 + week * 2.5)
    }
    let asOf = start.addingTimeInterval(1_728_000)
    let window = Glp1PK.Options(windowHoursBefore: 504, windowHoursAfter: 24, stepHours: 12)
    let levels = GLP1DrugCatalog.DrugID.allCases.flatMap { drug -> [Row] in
        Glp1PK.curve(drug: drug, doses: doses, asOf: asOf, options: window).map { sample -> Row in
            let at = asOf.addingTimeInterval(sample.tHours * 3600)
            return ["drug": drug.rawValue, "tHours": sample.tHours, "level": (sample.concentration * 1e9).rounded() / 1e9, "phase": Glp1PK.shotPhase(drug: drug, doses: doses, asOf: at).rawValue]
        }
    }
    let brands = ["Mounjaro 7.5 mg", "ozempic pen", " Wegovy ", "Rybelsus", "Lisinopril", "", "Bydureon", "SAXENDA"].map { name -> Row in
        ["name": name, "drug": GLP1DrugCatalog.detectDrugID(fromMedicationName: name)?.rawValue]
    }
    let accounts: [(String, UnitPreferences)] = [
        ("metric", .standard), ("other", UnitPreferences(weight: .lb, bloodPressure: .kPa, glucose: .mmolL, system: .imperial)),
    ]
    let targets = accounts.flatMap { name, units in ThresholdMetric.allCases.map { metric -> Row in
        let adapter = metric.unitAdapter(units), bounds = adapter.bounds(metric.bounds)
        return ["account": name, "metric": metric.rawValue, "unit": adapter.unit, "min": bounds.min, "max": bounds.max, "display": adapter.toDisplay(68.04), "canonical": adapter.toCanonical(7.35)]
    } }
    let ranges = MetricKind.allCases.compactMap { kind -> Row? in
        guard let range = MeasurementRanges.range(for: kind) else { return nil }
        return ["kind": kind.rawValue, "lower": range.lowerBound, "upper": range.upperBound]
    }
    let speeds: [Double] = [2.837, -1, 51, .nan, 0]
    var fixes: [WorkoutRouteLocation] = []
    for index in 0 ..< 5 {
        let step = Double(index)
        let latitude: Double = 51.48181234 + step * 0.0001234567
        let longitude: Double = 7.21623456 - step * 0.0001
        let altitude: Double? = index == 3 ? nil : 96.44
        let at = start.addingTimeInterval((4 - step) * 5)
        fixes.append(WorkoutRouteLocation(latitude: latitude, longitude: longitude, altitude: altitude, timestamp: at, speed: speeds[index]))
    }
    fixes.append(WorkoutRouteLocation(latitude: 91, longitude: 0, altitude: nil, timestamp: start, speed: nil))
    let track = WorkoutRouteWire.route(from: fixes)
    var tracks: [Row] = [["usable": track.usableCount, "track": encoded(track.route!)]]
    for (count, most) in [(10, 4), (7, 7), (5, 1), (0, 3), (20001, 6)] {
        tracks.append(["count": count, "max": most, "kept": WorkoutRouteWire.thinIndices(count: count, max: most)])
    }
    return [("typed", parsed), ("recorded", recorded), ("amounts", amounts), ("levels", levels), ("brands", brands), ("targets", targets), ("ranges", ranges), ("tracks", tracks)]
}
