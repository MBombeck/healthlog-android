// Expected values for the Kotlin tests, computed by the Swift code itself.
// Built together with files of the iOS source, see generate.sh.
import Foundation

struct Rounding: Encodable { let input: Double, rounded: Double }
struct Description: Encodable { let input: Double, text: String }
struct DateReading: Encodable { let text: String, milliseconds: Int64? }
struct DateWriting: Encodable { let milliseconds: Int64, text: String }
struct Number: Encodable { let locale: String, function: String, value: Double, digits: Int, text: String }
struct RowIdentity: Encodable { let milliseconds: Int64, timeOfDay: String?, id: String }

struct Vectors: Encodable {
    let rounding: [Rounding]
    let descriptions: [Description]
    let datesRead: [DateReading]
    let datesWritten: [DateWriting]
    let numbers: [Number]
    let doseHistoryIDs: [RowIdentity]
}

struct Holder: Decodable { let date: Date }
struct Box: Encodable { let date: Date }

func read(_ text: String) -> Int64? {
    let json = Data("{\"date\":\"\(text)\"}".utf8)
    guard let holder = try? JSONDecoder.hlDefault.decode(Holder.self, from: json) else { return nil }
    return Int64((holder.date.timeIntervalSince1970 * 1000).rounded())
}

func write(_ milliseconds: Int64) -> String {
    let encoder = JSONEncoder()
    encoder.dateEncodingStrategy = .iso8601
    let data = try! encoder.encode(Box(date: Date(timeIntervalSince1970: Double(milliseconds) / 1000)))
    return (try! JSONSerialization.jsonObject(with: data) as! [String: String])["date"]!
}

let locales = ["de_DE", "en_US", "en_GB", "es_ES", "es_MX", "fr_FR", "it_IT", "ko_KR", "nl_NL", "pl_PL", "ru_RU", "zh_CN"]
let values = [0, 0.5, 1, 1.25, 1.35, 9.995, 12.5, 99.95, 120, 999, 1234, 1234.5, 12345.678, 1_234_567.891, -0.4, -7.25]

var numbers: [Number] = []
for identifier in locales {
    let locale = Locale(identifier: identifier)
    for value in values {
        for digits in 0 ... 2 {
            numbers.append(Number(
                locale: identifier, function: "decimal", value: value, digits: digits,
                text: HLNumberFormat.decimal(value, fractionDigits: digits, locale: locale)
            ))
        }
        numbers.append(Number(
            locale: identifier, function: "decimalMaximumFractionDigits", value: value, digits: 1,
            text: HLNumberFormat.decimal(value, maximumFractionDigits: 1, locale: locale)
        ))
        numbers.append(Number(
            locale: identifier, function: "percent", value: value, digits: 1,
            text: HLNumberFormat.percent(value, fractionDigits: 1, locale: locale)
        ))
        numbers.append(Number(
            locale: identifier, function: "percentFraction", value: value, digits: 0,
            text: HLNumberFormat.percent(fraction: value, locale: locale)
        ))
    }
}

let vectors = Vectors(
    rounding: [0.5, 1.5, 2.5, -0.5, -1.5, -2.5, 0.49999999999999994, 1.005, 2.4999, -0.2, 0, 1e15 + 0.5, 3.7e18].map {
        Rounding(input: $0, rounded: $0.rounded())
    },
    descriptions: [
        0, -0.0, 1, 0.1, 100, 72.5, 1_780_000_000, 1_734_944_400.25, 12_345_678, 9_999_999.5, 0.001, 0.0001, 0.00012, 0.00001,
        123_456_789_012, 9_007_199_254_740_991, 9_007_199_254_740_992, 9_007_199_254_740_994, 1e16, 1.5e16, 1.2345678901234568e17,
        -2.5e-7, -40_000_000,
    ].map { Description(input: $0, text: "\($0)") },
    datesRead: [
        "2026-06-01T12:00:00.000Z", "2026-06-01T12:00:00Z", "2026-06-01T12:00:00+02:00", "2026-06-01T12:00:00.123+02:00",
        "2026-06-01T12:00:00.123456Z", "2026-06-01T12:00:00.9999Z", "2026-06-01", "2026-03-29", "2026-02-30", "2026-6-1", "2026-13-01",
        "2026-00-10", "2026-06-45", " 2026-06-01", "2026-06-01 ", "2026-06-0a", "20260601",
        "2026-06-01T12:00", "2026-06-01 12:00:00Z", "", "yesterday", "1970-01-01T00:00:00Z", "1965-05-05T05:05:05Z",
    ].map { DateReading(text: $0, milliseconds: read($0)) },
    datesWritten: [0, 1_780_000_000_000, 1_780_000_000_999, 1_780_000_000_500, -1500].map {
        DateWriting(milliseconds: $0, text: write($0))
    },
    numbers: numbers,
    doseHistoryIDs: [(1_780_000_000_000, "08:00"), (1_780_000_000_250, "08:00"), (0, nil)].map { milliseconds, time in
        let row = MedicationDoseHistoryRow(
            kind: "slot", at: Date(timeIntervalSince1970: Double(milliseconds) / 1000), timeOfDay: time, statusRaw: "missed"
        )
        return RowIdentity(milliseconds: Int64(milliseconds), timeOfDay: time, id: row.id)
    }
)

let encoder = JSONEncoder()
encoder.outputFormatting = [.sortedKeys, .prettyPrinted]
print(String(decoding: try! encoder.encode(vectors), as: UTF8.self))
