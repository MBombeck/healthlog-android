// How wide San Francisco sets the app's own texts, for TextWidthVectorTest.
// Arguments: Localizable.xcstrings. AppKit on purpose: UIKit on the Mac spaces a
// text for the smaller size it is shown at there, and is up to five percent wider
// than the phone; these widths are those of the pictures in docs/screenshots.
import AppKit

struct Catalogue: Decodable {
    struct Entry: Decodable { let localizations: [String: Localization]? }
    struct Localization: Decodable { let stringUnit: Unit? }
    struct Unit: Decodable { let value: String }
    let strings: [String: Entry]
}

/// `digits`: set with `.monospacedDigit()`.
struct Row: Encodable { let size: Int, weight: String, text: String, width: Double, digits: Bool? }

let catalogue = try! JSONDecoder().decode(Catalogue.self, from: Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[1])))
var texts: [String] = []
for entry in catalogue.strings.values {
    for language in ["de", "en"] {
        guard let text = entry.localizations?[language]?.stringUnit?.value else { continue }
        if !text.contains("%"), !text.contains("\n"), (4 ..< 60).contains(text.count), text.allSatisfy({ $0.isASCII || "äöüÄÖÜß".contains($0) }) { texts.append(text) }
    }
}
// The ones the tab bar and the cards of the medications show, and every 97th of the rest: always the same.
let shown = ["Lisinopril 10 mg", "Last intake", "30-day compliance", "today, 8:05 AM", "Take", "Skip", "Insights", "Einnahme dokumentieren"]
texts = shown + texts.sorted().enumerated().filter { $0.offset % 97 == 0 }.map(\.element)
let weights: [(String, NSFont.Weight)] = [("regular", .regular), ("medium", .medium), ("semibold", .semibold), ("bold", .bold)]
func width(_ text: String, _ font: NSFont) -> Double {
    let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.font: font]))
    return (CTLineGetTypographicBounds(line, nil, nil, nil) * 100).rounded() / 100
}
var rows = [10, 11, 12, 13, 14, 15, 16, 17].flatMap { size in
    weights.flatMap { name, weight in
        texts.map { Row(size: size, weight: name, text: $0, width: width($0, .systemFont(ofSize: CGFloat(size), weight: weight)), digits: nil) }
    }
}
// Values of rows: only their digits have one width, a hyphen, a point and a letter keep theirs.
let values = ["Self-hosted", "Apache-2.0", "2026-12-19T09:00:00Z", "2026-12-19", "1.51.0", "d06ce36", "128/82 mmHg", "09:41", "72.4 kg", "-1,250", "100 %"]
rows += [13, 15, 17].flatMap { size in
    weights.flatMap { name, weight in
        values.map { Row(size: size, weight: name, text: $0, width: width($0, .monospacedDigitSystemFont(ofSize: CGFloat(size), weight: weight)), digits: true) }
    }
}
let encoder = JSONEncoder()
encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
let lines = rows.map { String(decoding: try! encoder.encode($0), as: UTF8.self) }
print("[\n" + lines.joined(separator: ",\n") + "\n]")
