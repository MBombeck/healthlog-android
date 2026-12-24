import Foundation
@testable import HealthLogCore

/// Every language of the app, with the regions that write numbers or the clock in another way.
private let languages = ["de_DE", "de_AT", "de_CH", "en_US", "en_GB", "es_ES", "es_MX", "fr_FR", "it_IT", "ko_KR", "nl_NL", "pl_PL", "ru_RU", "zh_CN"]

/// Each language of the interface with every region it pairs with: English on a phone in Germany is `en_DE`.
private let regions = Locale.availableIdentifiers.filter { name in
    let parts = name.split(separator: "_")
    return parts.count == 2 && ["de", "en", "nl", "ko", "es", "ru"].contains(parts[0]) && parts[1].count == 2
}.sorted() + ["de", "en", "nl", "ko", "es", "ru", "zh_CN"]

private let accounts: [(String, UnitPreferences)] = [
    ("metric", .standard),
    ("imperial", UnitPreferences(weight: .lb, bloodPressure: .mmHg, glucose: .mgdL, system: .imperial)),
    ("other", UnitPreferences(weight: .kg, bloodPressure: .kPa, glucose: .mmolL, system: .metric)),
]

func formatRows() -> [(String, [Row])] {
    var values: [Row] = []
    for name in languages {
        let locale = Locale(identifier: name)
        for value in [0, 0.04, 1, 72.44, 999.96, 1234.5, 12_345, -0.4, -7.25] {
            for (symbol, unit) in [("kg", HLUnit.kilograms), ("%", .percent), ("", .plain)] {
                values.append(["language": name, "value": value, "unit": symbol, "text": HLValueFormat.string(value, unit: unit, locale: locale), "delta": HLValueFormat.delta(value, unit: unit, locale: locale)])
            }
        }
        for (first, second) in [(128.0, 82.0), (17.06, 10.9), (1234, 5)] {
            values.append(["language": name, "value": first, "second": second, "unit": "mmHg", "pair": HLValueFormat.pair(first, second, unit: .millimetersOfMercury, locale: locale)])
        }
        values.append(["language": name, "value": 8000, "unit": "", "typed": HLValueFormat.number(8000, grouping: .never, locale: locale), "exact": HLValueFormat.number(8000, fractionDigits: 2 ... 2, locale: locale)])
    }
    var clocks: [Row] = []
    for name in languages {
        for forced in ["", "h12", "h23"] {
            let locale = Locale(identifier: forced.isEmpty ? name : "\(name)@hours=\(forced)")
            for (at, zoneName) in [("2026-03-29T00:30:00Z", "Europe/Berlin"), ("2026-03-29T01:30:05Z", "Europe/Berlin"), ("2026-10-25T00:05:00Z", "Europe/Berlin"), ("2026-11-01T17:00:59Z", "America/New_York"), ("2026-06-01T22:00:00Z", "Europe/Berlin")] {
                clocks.append([
                    "language": name, "hours": forced, "at": instant(at), "zone": zoneName,
                    "short": HLTimeFormat.shortTime(instant(at), locale: locale, timeZone: zone(zoneName)),
                    "seconds": HLTimeFormat.timeWithSeconds(instant(at), locale: locale, timeZone: zone(zoneName)),
                ])
            }
            clocks.append(["language": name, "hours": forced, "minutes": 1450, "clock": HLTimeFormat.clock(minutesAfterMidnight: 1450, locale: locale)])
        }
    }
    // Every hour, where the words for the parts of the day differ.
    for name in ["zh_CN", "nl_NL", "ko_KR", "es_ES", "es_MX", "en_GB"] {
        for hour in 0 ..< 24 {
            clocks.append(["language": name, "hours": "h12", "minutes": hour * 60 + 5, "clock": HLTimeFormat.clock(minutesAfterMidnight: hour * 60 + 5, locale: Locale(identifier: "\(name)@hours=h12"))])
        }
    }
    let durations = languages.flatMap { name in [0, 29, 30, 3599, 3600, 25_920, 90_000].map { seconds -> Row in
        ["language": name, "seconds": seconds, "text": HLTimeFormat.duration(Double(seconds), locale: Locale(identifier: name)), "cell": MetricDurationFormat.cell(hours: Double(seconds) / 3600, locale: Locale(identifier: name))]
    } }
    let readings = languages.flatMap { name -> [Row] in
        // These read the language of the process, so each one gets its own.
        let process = Process(), output = Pipe()
        process.executableURL = Bundle.main.executableURL
        process.arguments = ["language", name, "-AppleLocale", name, "-AppleLanguages", "(\(name.prefix(2)))"]
        process.standardOutput = output
        try! process.run()
        let data = output.fileHandleForReading.readDataToEndOfFile()
        process.waitUntilExit()
        return (try! JSONSerialization.jsonObject(with: data) as! [[String: Any]]).map { $0 as Row }
    }
    let pairs = regions.map { name -> Row in
        func clocks(_ locale: Locale, _ minutes: [Int]) -> String {
            minutes.map { HLTimeFormat.clock(minutesAfterMidnight: $0, locale: locale) }.joined(separator: " | ")
        }
        let locale = Locale(identifier: name)
        return [
            "language": name, "number": HLValueFormat.string(1234.5, unit: .kilograms, locale: locale), "large": HLValueFormat.string(-1_234_567.8, unit: .plain, locale: locale),
            "percent": HLValueFormat.string(40.5, unit: .percent, locale: locale), "clocks": clocks(locale, [5, 485, 725, 1205]),
            "seconds": HLTimeFormat.timeWithSeconds(instant("2026-06-01T20:05:09Z"), locale: locale, timeZone: zone("UTC")),
            "twelve": clocks(Locale(identifier: "\(name)@hours=h12"), [5, 485, 1205]), "twentyFour": clocks(Locale(identifier: "\(name)@hours=h23"), [5, 485, 1205]),
            "durations": [0.0, 60, 3660, 7320].map { HLTimeFormat.duration($0, locale: locale) }.joined(separator: " | "),
        ]
    }
    return [("values", values), ("clocks", clocks), ("durations", durations), ("readings", readings), ("regions", pairs)]
}

func languageRows(_ name: String) -> [Row] {
    precondition(Locale.current.identifier == name, "the process speaks \(Locale.current.identifier) and not \(name)")
    var rows: [Row] = []
    let readings: [(MetricKind, [Double])] = [
        (.weight, [72.45, 0, 1234.56]), (.glucose, [97.4, 180]), (.bodyTemperature, [36.65]), (.waistCircumference, [88.2]), (.distanceWalkingRunning, [5230.4]),
        (.walkingSpeed, [1.34]), (.energyExpenditureKJ, [9120]), (.bodyTemperatureDeviation, [-0.25]), (.steps, [12_345]), (.bmi, [22.849]), (.pulse, [1e30]),
    ]
    for (account, units) in accounts {
        for (kind, values) in readings {
            for value in values {
                rows.append([
                    "language": name, "account": account, "kind": kind.rawValue, "value": value, "label": units.unitLabel(for: kind),
                    "text": MetricValueFormatter.formatScalar(value, kind: kind, units: units),
                    "series": MetricValueFormatter.formatScalar(value, kind: kind, units: units, glucose: .seriesPreConvertedGlucose),
                    "displayed": units.displayValue(value, kind: kind), "delta": units.displayDelta(value, kind: kind), "back": units.canonicalValue(fromDisplayed: value, kind: kind),
                    "formatted": units.transform(for: kind).formatted(value),
                ])
            }
        }
        for (systolic, diastolic) in [(128.4, 82.5), (1200, 80)] {
            rows.append(["language": name, "account": account, "kind": "bloodPressure", "value": systolic, "second": diastolic, "text": MetricValueFormatter.formatBloodPressure(systolic: systolic, diastolic: diastolic, units: units)])
        }
    }
    for value in [0.5, 0.8, 1.5, 2.3333, 15, 1234.5678] {
        rows.append(["language": name, "unitsPerDose": value, "text": MedicationUnitsPerDose.from(decimal: value).label])
    }
    for hours in [0, 6.78, 7.999, 25.5] {
        rows.append(["language": name, "hours": hours, "text": MetricDurationFormat.clock(hours: hours), "axis": MetricDurationFormat.axisLabel(hours: hours)])
    }
    return rows
}
