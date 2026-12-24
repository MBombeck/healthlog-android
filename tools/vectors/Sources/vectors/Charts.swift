import Foundation
@testable import HealthLogCore

private func ends(_ range: ClosedRange<Double>) -> [Double] { [range.lowerBound, range.upperBound] }

func chartRows() -> [(String, [Row])] {
    var dice = Dice(state: 7)
    var series: [[Double]] = [
        [], [0], [72.4], [100], [-3.2, 4.1], [128, 82, 131, 79], [97, 98, 99, 100], [0.4, 0.9], [1e-9, 2e-9], [12_000, 3000, 15_250], [6.8, 7.2, 7.4], [81.4, 83],
        [0, 0], [-5, -5], [99.5, 100.2], [0.3, 0.1, 0.2],
    ]
    for _ in 0 ..< 40 {
        let base = Double(dice.roll(4000)) / 10, spread = Double(1 + dice.roll(900)) / 10
        series.append((0 ..< 3 + dice.roll(5)).map { _ in ((base + Double(dice.roll(100)) / 100 * spread) * 10).rounded() / 10 })
    }
    let domains = series.flatMap { values in [false, true].map { cap -> Row in
        let domain = MetricChartScale.yDomain(values: values, capsAtHundred: cap)
        return [
            "values": values, "cap": cap, "y": ends(domain), "tick": MetricChartScale.tickStep(for: domain), "hours": ends(MetricDurationFormat.hourDomain(values: values)),
            "widened": [4, 10, 20].map { ends(MetricChartScale.widened(domain, toSpan: $0, capsAtHundred: cap)) },
        ]
    } }

    let steps = [0, 0.03, 0.4, 1, 3.9, 4, 4.01, 8, 10, 12, 20, 21, 100, 1234, 1e6].flatMap { span in [0, 1, 75, 2400].map { magnitude -> Row in
        ["span": span, "magnitude": magnitude, "step": MetricChartScale.gridStep(span: span, magnitude: magnitude)]
    } }

    let day = instant("2026-10-25T09:00:00Z")
    func points(_ values: [Double], second: Bool) -> [SeriesPoint] {
        values.enumerated().map { SeriesPoint(id: "\($0)", at: day.addingTimeInterval(Double($0) * -21600), value: $1, secondary: second ? $1 * 0.64 : nil) }
    }
    let target = [
        SeriesReferenceLine(value: 135, kind: .upper, source: .personal, labelKey: "series.reference.targetUpper", label: "x"),
        SeriesReferenceLine(value: 90, kind: .lower, source: .clinical, label: "y"),
        SeriesReferenceLine(value: 85, kind: .upper, source: .clinical, appliesTo: .secondary, label: "z"),
    ]
    var values: [Row] = []
    for (kind, unit) in [(MetricKind.bloodPressure, "mmHg"), (.bloodPressure, "kPa"), (.weight, "kg"), (.weight, "lb"), (.pulse, "bpm"), (.spo2, "%"), (.sleep, "h"), (.dayStrain, "von 21")] {
        for data in [[128, 131.5, 119], [97, 98], [7.25], []] {
            for (log, lines) in [(false, []), (false, target), (true, target), (true, [])] as [(Bool, [SeriesReferenceLine])] {
                let points = points(data, second: kind == .bloodPressure)
                let domain = MetricChartScale.valueDomain(points: points, references: lines, kind: kind, unit: unit, useLog: log)
                let stats = MetricChartMath.statsFor(points)
                values.append([
                    "kind": kind.rawValue, "unit": unit, "points": encoded(points), "lines": encoded(lines), "log": log, "domain": ends(domain),
                    "tick": MetricDurationFormat.isDuration(kind) ? 1 : (log ? nil : MetricChartScale.tickStep(for: domain)),
                    "bands": MetricTargetBand.bands(from: lines).map { [$0.lower, $0.upper] },
                    "stats": [stats.mean, stats.min, stats.max, stats.stdDev],
                    "axisUnit": MetricDurationFormat.axisUnit(unit, kind: kind), "cellUnit": MetricDurationFormat.cellUnit(unit, kind: kind),
                    "target": MetricChartMath.targetType(for: kind), "band": MetricChartMath.bandTargetType(for: kind),
                ])
            }
        }
    }

    var periods: [Row] = []
    for zoneName in ["Europe/Berlin", "America/New_York", "Pacific/Auckland", "Africa/Cairo", "America/Havana"] {
        for now in ["2026-03-29T08:00:00Z", "2026-10-25T23:30:00Z", "2026-11-01T12:00:00Z", "2026-04-24T01:00:00Z"].map(instant) {
            for range in ChartDetailStore.Range.allCases {
                for dates in [[], [now.addingTimeInterval(-86400 * 40), now.addingTimeInterval(3600)]] {
                    let domain = MetricChartScale.xDomain(for: range, dates: dates, now: now, calendar: calendar(zoneName))
                    periods.append(["zone": zoneName, "now": now, "days": range.rawValue, "dates": dates, "domain": domain.map { [$0.lowerBound, $0.upperBound] }])
                }
            }
        }
    }

    var days: [Row] = []
    for zoneName in ["Europe/Berlin", "America/New_York", "Asia/Kolkata", "Africa/Cairo"] {
        for (count, second) in [(0, false), (1, false), (9, true), (14, false), (30, true)] {
            for perPoint in [false, true] {
                let points = (0 ..< count).map { index in
                    SeriesPoint(id: "\(index)", at: day.addingTimeInterval(Double(index) * -4.75 * 3600), value: 60 + Double(dice.roll(400)) / 10, secondary: second ? 40 + Double(dice.roll(300)) / 10 : nil)
                }
                let stats = SeriesDayStats(points: points, timeZone: zone(zoneName), perPoint: perPoint)
                func list(_ part: SeriesDayStats.Component?) -> [Double]? { part.map { [$0.min, $0.max, $0.mean, $0.median, Double($0.count)] } }
                days.append(["zone": zoneName, "points": encoded(points), "perPoint": perPoint, "primary": list(stats.primary), "secondary": list(stats.secondary)])
            }
        }
    }

    // Midnight does not exist on the day the clocks of Havana go on.
    var weeks: [Row] = []
    let stored = UserDefaults(suiteName: "dev.healthlog.vectors")!
    for zoneName in ["Europe/Berlin", "America/Havana", "Pacific/Auckland"] {
        for last in [day, instant("2026-03-12T09:00:00Z")] {
            for iso in [1, 6, 7] {
                HLWeekStart.record(weekStart: nil, weekStartDay: iso, defaults: stored)
                let points = (0 ..< 24).map { SeriesPoint(id: "\($0)", at: last.addingTimeInterval(Double($0) * -19.5 * 3600), value: 60 + Double(dice.roll(400)) / 10, secondary: nil) }
                let means = SeriesDownsampler.aggregate(points, by: .week, calendar: HLWeekStart.bucketCalendar(calendar(zoneName), defaults: stored))
                weeks.append(["zone": zoneName, "iso": iso, "points": encoded(points), "starts": means.map(\.at), "means": means.map(\.value)])
            }
        }
    }
    HLWeekStart.forget(defaults: stored)
    return [("domains", domains), ("steps", steps), ("values", values), ("periods", periods), ("dayStats", days), ("weeks", weeks)]
}
