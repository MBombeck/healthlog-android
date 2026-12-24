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
    ("EEEEMMMdjm", Date.FormatStyle().weekday(.wide).day().month().hour().minute()),
]
var rows: [Row] = []
for identifier in ["de_DE", "en_US", "en_GB", "en_CA", "es_ES", "ko_KR", "nl_NL"] {
    for at in [1_796_032_800, 1_772_348_400, 1_772_320_200, 1_772_373_600] as [Int64] {
        for (skeleton, form) in forms {
            var form = form.locale(Locale(identifier: identifier))
            form.timeZone = TimeZone(identifier: zone)!
            rows.append(Row(locale: identifier, skeleton: skeleton, text: Date(timeIntervalSince1970: Double(at)).formatted(form), at: at, zone: zone))
        }
        // The clock the account asks for, against the one of the language (HLDateFormat.dateTimeLocale).
        for (suffix, cycle) in [("hm", .oneToTwelve), ("Hm", .zeroToTwentyThree)] as [(String, Locale.HourCycle)] {
            for (skeleton, form) in forms where skeleton.hasSuffix("djm") && skeleton != "MMMdjm" {
                var components = Locale.Components(locale: Locale(identifier: identifier))
                components.hourCycle = cycle
                var form = form.locale(Locale(components: components))
                form.timeZone = TimeZone(identifier: zone)!
                rows.append(Row(
                    locale: identifier, skeleton: skeleton.dropLast(2) + suffix,
                    text: Date(timeIntervalSince1970: Double(at)).formatted(form), at: at, zone: zone
                ))
            }
        }
    }
}
let encoder = JSONEncoder()
encoder.outputFormatting = [.sortedKeys, .prettyPrinted]
print(String(decoding: try! encoder.encode(rows), as: UTF8.self))
