import Foundation
@testable import HealthLogCore

typealias Row = [String: Any?]

/// Dates are milliseconds, nothing is null, keys are sorted.
func json(_ value: Any?) -> String {
    let data = try! JSONSerialization.data(withJSONObject: plain(value), options: [.sortedKeys, .withoutEscapingSlashes, .fragmentsAllowed])
    return String(decoding: data, as: UTF8.self)
}

private func plain(_ value: Any?) -> Any {
    guard let value else { return NSNull() }
    switch value {
    case let date as Date: return milliseconds(date)
    case let row as Row: return row.mapValues(plain)
    case let list as [Any?]: return list.map(plain)
    case let number as Double where !number.isFinite: return "\(number)"
    default: return value
    }
}

func milliseconds(_ date: Date) -> Int64 {
    Int64((date.timeIntervalSince1970 * 1000).rounded())
}

func instant(_ text: String) -> Date {
    ISO8601DateFormatter.plain.date(from: text)!
}

func zone(_ name: String) -> TimeZone {
    TimeZone(identifier: name)!
}

func calendar(_ name: String) -> Calendar {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = zone(name)
    return calendar
}

/// What the server would send, as the text both sides decode.
func text(_ object: Any) -> String {
    json(object)
}

func decode<T: Decodable>(_ type: T.Type, _ text: String) -> T? {
    try? JSONDecoder.hlDefault.decode(type, from: Data(text.utf8))
}

/// Encoded by the app and read back, so the two sides compare values and not spelling.
func encoded(_ value: some Encodable) -> Any {
    let encoder = JSONEncoder()
    encoder.dateEncodingStrategy = .iso8601
    return try! JSONSerialization.jsonObject(with: encoder.encode(value), options: .fragmentsAllowed)
}

func medication(_ fields: Row) -> (text: String, medication: Medication) {
    var row: Row = ["id": "m1", "name": "A", "dose": "1 mg"]
    row.merge(fields) { $1 }
    let text = text(row)
    return (text, decode(MedicationWireDTO.self, text)!.toDomain())
}

func describe(_ time: TimeOfDay) -> String {
    String(format: "%02d:%02d", time.hour, time.minute)
}

func describe(_ days: Set<Weekday>?) -> String {
    guard let days else { return "none" }
    return days.map { String($0.rawValue) }.sorted().joined(separator: ",")
}

func describe(_ cadence: Cadence) -> String {
    switch cadence {
    case .daily: "daily"
    case let .weekdays(days): "weekdays \(describe(days))"
    case let .everyNWeeks(interval, days): "everyNWeeks \(interval) \(describe(days))"
    case let .monthly(day): "monthly \(day)"
    case let .everyNMonths(interval, day): "everyNMonths \(interval) \(day)"
    case let .yearly(month, day): "yearly \(month) \(day)"
    case let .rolling(days): "rolling \(days)"
    case .oneShot: "oneShot"
    case .asNeeded: "asNeeded"
    case let .cyclic(on, off): "cyclic \(on) \(off)"
    case let .legacy(days, interval): "legacy \(describe(days)) \(interval)"
    }
}

/// The same numbers on every run.
struct Dice {
    var state: UInt64

    mutating func roll(_ sides: Int) -> Int {
        state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        return Int((state >> 33) % UInt64(sides))
    }

    mutating func pick<T>(_ list: [T]) -> T {
        list[roll(list.count)]
    }
}
