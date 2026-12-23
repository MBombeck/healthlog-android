// How much room each Apple symbol of map.txt takes at 100 points: the frame a
// view gets, the part of it that is drawn, the baseline. Numbers only.
// Needs a Mac with Xcode, no simulator; see port/fonts/README.md for the call.
import SwiftUI
import UIKit

struct Metrics: Encodable { let width, height, baseline: Double; let ink: [Double] }

func ink(_ image: UIImage) -> [Double] {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    let size = CGSize(width: ceil(image.size.width), height: ceil(image.size.height))
    let drawn = UIGraphicsImageRenderer(size: size, format: format).image { _ in image.draw(at: .zero) }.cgImage!
    let width = drawn.width, height = drawn.height
    var alpha = [UInt8](repeating: 0, count: width * height)
    let context = CGContext(
        data: &alpha, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
        space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.alphaOnly.rawValue
    )!
    context.draw(drawn, in: CGRect(x: 0, y: 0, width: width, height: height))
    var left = width, right = 0, top = height, bottom = 0
    for y in 0 ..< height { for x in 0 ..< width where alpha[y * width + x] > 100 {
        left = min(left, x); right = max(right, x + 1); top = min(top, y); bottom = max(bottom, y + 1)
    } }
    return [Double(left), Double(top), Double(right), Double(bottom)]
}

let names = try! String(contentsOfFile: CommandLine.arguments[1], encoding: .utf8).split(separator: "\n")
    .filter { !$0.hasPrefix("#") }.map { $0.split(separator: "|")[0].trimmingCharacters(in: .whitespaces) }
let weights: [(String, UIImage.SymbolWeight)] = [("regular", .regular), ("medium", .medium), ("semibold", .semibold), ("bold", .bold)]
var result: [String: [String: Metrics]] = [:]
for name in names {
    for (label, weight) in weights {
        guard let image = UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: 100, weight: weight)) else {
            fatalError("\(name) is no Apple symbol")
        }
        result[name, default: [:]][label] = Metrics(
            width: image.size.width, height: image.size.height, baseline: image.baselineOffsetFromBottom ?? 0, ink: ink(image)
        )
    }
}
let encoder = JSONEncoder()
encoder.outputFormatting = [.sortedKeys]
print(String(decoding: try! encoder.encode(result), as: UTF8.self))
