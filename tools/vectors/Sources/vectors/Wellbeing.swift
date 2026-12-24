import Foundation
@testable import HealthLogCore

typealias Engine = CyclePredictionEngine

/// Histories of a cycle: regular ones, short and long ones, a gap somebody forgot to log, both signs of an ovulation.
func cycleRows() -> [(String, [Row])] {
    var dice = Dice(state: 20_261_130)
    var predictions: [Row] = []
    // The first days run over the end of February and both changes of the clocks.
    for (round, firstDay) in ["2026-01-04", "2025-12-20", "2028-01-30", "2026-08-02", "2026-03-01"].enumerated() {
        for shape in 0 ..< 48 {
            let count = shape % 8
            let usual = [28, 24, 31, 35, 21, 45][shape % 6]
            var starts = [firstDay]
            for index in 0 ..< max(0, count - 1) {
                let length = shape % 5 == 4 && index == 2 ? usual * 2 : usual + dice.roll(shape % 3 * 3 + 1) - shape % 3
                starts.append(Engine.addDays(starts[starts.count - 1], length))
            }
            var cycles: [Row] = []
            for start in starts where count > 0 {
                let end: String? = shape % 4 == 1 ? Engine.addDays(start, 2 + dice.roll(6)) : nil
                cycles.append(["startDate": start, "periodEndDate": end])
            }
            let last = starts[starts.count - 1]
            let today = Engine.addDays(last, dice.roll(38))
            var logs: [Row] = []
            let logged = shape % 7 == 6 ? 0 : dice.roll(34) + 1
            for offset in 0 ..< logged {
                if dice.roll(6) == 0 { continue }
                let hundredths = 3640 + dice.roll(12) + (offset > 13 ? 27 : 0)
                let temperature: Double? = shape % 3 == 0 ? Double(hundredths) / 100 : nil
                let flow: String? = offset < 5 ? dice.pick(["LIGHT", "MEDIUM", "HEAVY", "SPOTTING", "NONE"]) : nil
                let test: String? = dice.roll(9) == 0 ? dice.pick(["NEGATIVE", "LH_SURGE", "INDETERMINATE"]) : nil
                let mucus: String? = offset > 7 && offset < 15 ? dice.pick(["DRY", "STICKY", "CREAMY", "WATERY", "EGG_WHITE"]) : nil
                logs.append(["date": Engine.addDays(last, offset), "flow": flow, "temperature": temperature, "test": test, "mucus": mucus])
            }
            var nights: [Row] = []
            for offset in 0 ..< (shape % 3 == 2 ? 24 : 0) {
                let hundredths = 3610 + dice.roll(10) + (offset > 14 ? 30 : 0)
                nights.append(["date": Engine.addDays(last, offset), "value": Double(hundredths) / 100])
            }
            let goal = dice.pick(Engine.CycleTrackingGoal.allCases)
            let typicalCycle: Int? = dice.roll(3) == 0 ? 20 + dice.roll(20) : nil
            let typicalPeriod: Int? = dice.roll(3) == 0 ? 1 + dice.roll(14) : nil
            let luteal: Int? = dice.roll(3) == 0 ? 8 + dice.roll(12) : nil
            let profile: Row = ["goal": goal.rawValue, "cycle": typicalCycle, "period": typicalPeriod, "luteal": luteal]
            let answer = Engine.predictCycle(
                cycles: cycles.map { Engine.CycleInput(startDate: $0["startDate"] as! String, periodEndDate: $0["periodEndDate"] as? String) },
                dayLogs: logs.map { log in
                    Engine.DayLogInput(
                        date: log["date"] as! String,
                        flow: (log["flow"] as? String).flatMap { Engine.FlowLevel(rawValue: $0) },
                        basalBodyTempC: log["temperature"] as? Double,
                        ovulationTest: (log["test"] as? String).flatMap { Engine.OvulationTest(rawValue: $0) },
                        cervicalMucus: (log["mucus"] as? String).flatMap { Engine.CervicalMucus(rawValue: $0) }
                    )
                },
                profile: Engine.CycleProfileInput(goal: goal, typicalCycleLength: typicalCycle, typicalPeriodLength: typicalPeriod, lutealPhaseLength: luteal),
                today: today,
                nights: nights.map { Engine.NightlyTempInput(date: $0["date"] as! String, valueC: $0["value"] as! Double) }
            )
            var row: Row = ["name": "\(round).\(shape)", "cycles": cycles, "logs": logs, "nights": nights, "profile": profile, "today": today]
            row["method"] = answer.method.rawValue
            row["next"] = answer.nextPeriodStart
            row["low"] = answer.nextPeriodStartLow
            row["high"] = answer.nextPeriodStartHigh
            row["period"] = answer.predictedPeriodLength
            row["fertileStart"] = answer.fertileWindowStart
            row["fertileEnd"] = answer.fertileWindowEnd
            row["ovulation"] = answer.predictedOvulation
            row["confirmed"] = answer.ovulationConfirmed
            row["confidence"] = answer.confidence
            row["label"] = answer.confidenceLabel.rawValue
            row["observed"] = answer.cyclesObserved
            row["learning"] = answer.stillLearning
            row["length"] = answer.estimatedCycleLength
            row["deviation"] = answer.estimatedCycleSd
            predictions.append(row)
        }
    }

    var phases: [Row] = []
    for (start, length) in [("2026-02-14", 28), ("2026-10-11", 21), ("2027-12-20", 35), ("2028-02-20", 16)] {
        for (period, luteal, ovulation) in [(nil, nil, nil), (3, 10, nil), (7, 40, nil), (5, 14, 9), (12, 12, 40)] as [(Int?, Int?, Int?)] {
            let cycle = Engine.PhaseCycle(
                startDate: start, nextStart: Engine.addDays(start, length), ovulationDate: ovulation.map { Engine.addDays(start, $0) },
                periodLength: period, lutealLength: luteal
            )
            let series = Engine.phaseSeries(from: Engine.addDays(start, -2), to: Engine.addDays(start, length + 1), cycle: cycle)
            phases.append([
                "start": start, "next": cycle.nextStart, "ovulation": cycle.ovulationDate, "period": period, "luteal": luteal,
                "days": series.map { "\($0.date) \($0.phase?.rawValue ?? "none") \($0.dayOfCycle.map(String.init) ?? "none")" },
            ])
        }
    }

    var windows: [Row] = []
    for today in ["2026-11-30", "2028-02-29", "2027-01-01"] {
        for back in [-26, -13, -4, -3, -1, 0, 2, 5, 6, 7, 14, 30] {
            // The first and the last day of a month that lies so many months away.
            var utc = Calendar(identifier: .gregorian)
            utc.timeZone = .gmt
            let month = utc.date(byAdding: .month, value: back, to: instant("\(today.prefix(7))-01T12:00:00Z"))!
            let next = utc.date(byAdding: .month, value: 1, to: month)!
            let first = CycleCalendarKey.of(month, utc), last = CycleCalendarKey.of(utc.date(byAdding: .day, value: -1, to: next)!, utc)
            let window = CycleCalendarWindow.covering(monthStart: first, monthEnd: last, today: today)
            windows.append(["today": today, "first": first, "last": last, "from": window.from, "to": window.to, "anchor": window.dayAnchor])
        }
    }

    var distances: [Row] = []
    for (a, b) in [("2026-03-30", "2026-03-28"), ("2026-10-24", "2026-10-26"), ("2028-03-01", "2028-02-28"), ("2027-03-01", "2027-02-28"), ("2026-02-31", "2026-03-01"),
                   ("2026-13-01", "2026-01-01"), ("2026-1-1", "2026-01-01"), ("", "2026-01-01"), ("1969-12-31", "1970-01-01"), ("2026-01-01T00", "2026-01-01")] {
        distances.append(["a": a, "b": b, "days": Engine.dayDiff(a, b), "later": Engine.addDays(a, 45), "earlier": Engine.addDays(a, -400)])
    }
    return [("predictions", predictions), ("phases", phases), ("windows", windows), ("days", distances)]
}

private enum CycleCalendarKey {
    static func of(_ date: Date, _ calendar: Calendar) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }
}

/// Every total a questionnaire can have, and what the ninth question does.
func checkRows() -> [(String, [Row])] {
    var totals: [Row] = []
    var items: [Row] = []
    var dice = Dice(state: 9)
    for instrument in MentalHealthInstrument.allCases {
        for total in 0 ... instrument.maxScore + 1 {
            totals.append(["instrument": instrument.rawValue, "total": total, "band": instrument.severityBand(forTotal: total), "talk": instrument.needsFollowUp(forTotal: total)])
        }
        for round in 0 ..< 12 {
            var answers = (0 ..< instrument.itemCount).map { _ in dice.roll(instrument.itemMax + 1) }
            if round < 3 { answers[instrument.itemCount - 1] = round }
            if round == 3 { answers.removeLast() }
            items.append(["instrument": instrument.rawValue, "items": answers, "total": instrument.scoreTotal(items: answers), "help": instrument.isSafetyFlagged(items: answers)])
        }
    }
    return [("totals", totals), ("items", items)]
}

/// A year of moods as the server sends them, over both changes of the clocks.
func moodRows() -> [(String, [Row])] {
    var dice = Dice(state: 77)
    var insights: [Row] = []
    for (zoneName, now) in [("Europe/Berlin", "2026-03-30T06:10:00Z"), ("Europe/Berlin", "2026-10-26T22:50:00Z"), ("America/New_York", "2026-11-02T04:30:00Z"), ("Pacific/Auckland", "2026-04-06T11:00:00Z")] {
        for (count, spread, server) in [(0, 1, false), (1, 1, false), (6, 9, false), (40, 60, false), (90, 70, false), (30, 200, true), (12, 20, true)] {
            var entries: [Row] = []
            for index in 0 ..< count {
                let ago = Double(dice.roll(spread * 1440)) * 60
                let level: String = dice.pick(["LAUSIG", "SCHLECHT", "OKAY", "GUT", "SUPER_GUT", "NEU"])
                var tags: [String] = []
                for _ in 0 ..< dice.roll(3) { tags.append(dice.pick(["walk", "coffee", "note:alt", "late"])) }
                let at: String = ISO8601DateFormatter.plain.string(from: instant(now).addingTimeInterval(-ago))
                entries.append(["id": "m\(index)", "mood": level, "tags": tags, "moodLoggedAt": at])
            }
            var sentAnalytics: String?
            if server {
                var days: [Row] = []
                for index in 0 ..< 20 {
                    let score = Double(10 + dice.roll(40)) / 10
                    days.append(["date": Engine.addDays("2026-10-26", -index * 5), "score": score, "samples": 1 + dice.roll(3)])
                }
                let up: Row = ["slope": 0.04, "direction": "up"], down: Row = ["slope": -0.02, "direction": "down"]
                // Without the longer slope the shorter one names the direction.
                var summary: Row = ["slope7": up, "slope90": 0.01]
                if count == 30 { summary.merge(["slope30": down, "avg30LastMonth": 3.25] as Row) { $1 } }
                sentAnalytics = text(["entries": days, "summary": summary] as Row)
            }
            let windows: [Int?] = [nil, 7, 30, 90]
            let window: Int? = dice.pick(windows)
            let sent: String = text(entries)
            let moods = decode([MoodEntry].self, sent)!
            let result = MoodInsights.compute(
                entries: moods, now: instant(now), calendar: calendar(zoneName),
                enrichment: sentAnalytics.flatMap { decode(MoodAnalyticsEnrichment.self, $0) }, windowDays: window
            )
            var points: [MoodTrendChart.Entry] = []
            for mood in moods { if let score = mood.score { points.append(MoodTrendChart.Entry(date: mood.recordedAt, score: score)) } }
            let series = MoodTrendSeries(entries: points, calendar: calendar(zoneName))
            let averages = result.dailyAverages.map { [$0.day, $0.average, $0.sampleCount] as [Any?] }
            let tags = result.tagDeltas.map { [$0.tag, $0.average, $0.delta, $0.count] as [Any?] }
            let daily = series.daily.map { [$0.date, $0.score] as [Any?] }
            let week = series.movingAverage.map { [$0.date, $0.score] as [Any?] }
            var row: Row = ["zone": zoneName, "now": instant(now), "entries": sent, "analytics": sentAnalytics, "window": window]
            row["days"] = averages
            row["latest"] = result.latestScore
            row["mean"] = result.mean
            row["avg30"] = result.avg30
            row["prior"] = result.avg30PriorPeriod
            row["slopes"] = [result.slope7, result.slope30, result.slope90] as [Any?]
            row["direction"] = result.trendDirection?.rawValue
            row["tags"] = tags
            row["count"] = result.entryCount
            row["daily"] = daily
            row["week"] = week
            row["trendMean"] = series.mean
            insights.append(row)
        }
    }
    return [("insights", insights)]
}
