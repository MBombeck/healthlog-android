// Letter spacing that makes the app's texts as wide as San Francisco sets them,
// in parts of the text size: prints the table in Font.kt.
// Arguments: the folder with the built fonts, Localizable.xcstrings.
// Needs a Mac with Xcode, no simulator; see README.md for the call.
import UIKit

struct Catalogue: Decodable {
    struct Entry: Decodable { let localizations: [String: Localization]? }
    struct Localization: Decodable { let stringUnit: Unit? }
    struct Unit: Decodable { let value: String }
    let strings: [String: Entry]
}

let folder = CommandLine.arguments[1]
let catalogue = try! JSONDecoder().decode(Catalogue.self, from: Data(contentsOf: URL(fileURLWithPath: CommandLine.arguments[2])))
var texts: [String] = []
for entry in catalogue.strings.values {
    for language in ["de", "en", "es", "nl"] {
        guard let text = entry.localizations?[language]?.stringUnit?.value else { continue }
        if !text.contains("%"), !text.contains("\n"), text.count < 90 { texts.append(text) }
    }
}
// Every 16th is enough, and always the same ones.
texts = texts.sorted().enumerated().filter { $0.offset % 16 == 0 }.map(\.element)
let figures = ["128/82", "1.234", "72,4", "0123456789", "98", "120", "7:30", "36,6", "81.5", "5"]

func width(_ texts: [String], _ font: CTFont) -> Double {
    texts.reduce(0) { sum, text in
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.init(kCTFontAttributeName as String): font]))
        return sum + CTLineGetTypographicBounds(line, nil, nil, nil)
    }
}

/// Figures of equal width, in either font.
func fixed(_ font: CTFont, _ size: CGFloat) -> CTFont {
    let feature = [kCTFontOpenTypeFeatureTag: "tnum", kCTFontOpenTypeFeatureValue: 1] as [CFString: Any]
    return CTFontCreateCopyWithAttributes(font, size, nil, CTFontDescriptorCreateWithAttributes([kCTFontFeatureSettingsAttribute: [feature]] as CFDictionary))
}

func row(_ file: String, _ sizes: [CGFloat], _ texts: [String], fixedDigits: Bool = false, _ apple: (CGFloat) -> UIFont) {
    let data = CGFont(CGDataProvider(url: URL(fileURLWithPath: "\(folder)/\(file).ttf") as CFURL)!)!
    let letters = Double(texts.reduce(0) { $0 + $1.count })
    let spacing = sizes.map { size in
        let fonts = [apple(size) as CTFont, CTFontCreateWithGraphicsFont(data, size, nil, nil)].map { fixedDigits ? fixed($0, size) : $0 }
        let missing = width(texts, fonts[0]) - width(texts, fonts[1])
        return String(format: "%d to %.4ff", Int(size), missing / letters / Double(size))
    }
    print("\(file)\(fixedDigits ? " tnum" : ""): \(spacing.joined(separator: ", "))")
}

for (name, weight) in [("regular", UIFont.Weight.regular), ("medium", .medium), ("semibold", .semibold), ("bold", .bold)] {
    row("text_\(name)", [9, 11, 12, 13, 14, 15, 16, 17, 19], texts) { .systemFont(ofSize: $0, weight: weight) }
    row("text_display_\(name)", [20, 22, 28, 34, 44], texts) { .systemFont(ofSize: $0, weight: weight) }
}
let rounded: (CGFloat) -> UIFont = { size in
    UIFont(descriptor: UIFont.systemFont(ofSize: size, weight: .bold).fontDescriptor.withDesign(.rounded)!, size: size)
}
for fixedDigits in [false, true] {
    row("rounded_bold", [11, 13, 15, 17, 19], figures, fixedDigits: fixedDigits, rounded)
    row("rounded_display_bold", [20, 22, 28, 34, 44], figures, fixedDigits: fixedDigits, rounded)
}
for style in [UIFont.TextStyle.largeTitle, .title1, .title2, .title3, .headline, .body, .callout, .subheadline, .footnote, .caption1, .caption2] {
    let font = UIFont.preferredFont(forTextStyle: style)
    print(style.rawValue, font.pointSize, "line", font.lineHeight + font.leading)
}
