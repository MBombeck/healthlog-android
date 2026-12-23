// Dates as Foundation writes them, for HLDateFormatTest. Run: swiftc -o dates dates.swift && ./dates > values/dates.json
import Foundation

struct Row: Encodable { let locale, skeleton, text: String; let at: Int64; let zone: String }

let zone = "Europe/Berlin"
let forms: [(String, Date.FormatStyle)] = [
    ("yMd", .init(date: .numeric, time: .omitted)), ("yMMMd", .init(date: .abbreviated, time: .omitted)),
    ("yMMMMd", .init(date: .long, time: .omitted)), ("yMMMMEEEEd", .init(date: .complete, time: .omitted)),
    ("yMdjm", .init(date: .numeric, time: .shortened)), ("yMMMdjm", .init(date: .abbreviated, time: .shortened)),
    ("yMMMMdjm", .init(date: .long, time: .shortened)), ("yMMMMEEEEdjm", .init(date: .complete, time: .shortened)),
    ("MMMd", Date.FormatStyle().day().month()), ("EEEE", Date.FormatStyle().weekday(.wide)), ("EEE", Date.FormatStyle().weekday(.abbreviated)),
    ("EEEEMMMd", Date.FormatStyle().weekday(.wide).day().month()), ("yMMMM", Date.FormatStyle().month(.wide).year()),
    ("yyMMM", Date.FormatStyle().month(.abbreviated).year(.twoDigits)), ("jm", Date.FormatStyle().hour().minute()),
    ("MMMdjm", Date.FormatStyle().day().month(.abbreviated).hour().minute()),
]
var rows: [Row] = []
for identifier in ["de_DE", "en_US", "en_GB", "es_ES", "ko_KR", "nl_NL"] {
    for at in [1_796_032_800, 1_772_348_400] as [Int64] {
        for (skeleton, form) in forms {
            var form = form.locale(Locale(identifier: identifier))
            form.timeZone = TimeZone(identifier: zone)!
            rows.append(Row(locale: identifier, skeleton: skeleton, text: Date(timeIntervalSince1970: Double(at)).formatted(form), at: at, zone: zone))
        }
    }
}
let encoder = JSONEncoder()
encoder.outputFormatting = [.sortedKeys, .prettyPrinted]
print(String(decoding: try! encoder.encode(rows), as: UTF8.self))
