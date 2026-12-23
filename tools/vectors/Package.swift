// swift-tools-version: 6.0
//
// Runs the calculation cores of the iOS app and prints what they answer.
// generate.sh copies the Swift files of an iOS checkout to `core/ios`, cuts the
// pure parts out of a few view files into `core/cut` and writes `core/sources`,
// the iOS repository's own list of what builds without UIKit.
import Foundation
import PackageDescription

let list = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("core/sources")
let sources = try String(contentsOf: list, encoding: .utf8).split(separator: "\n").map(String.init)

let package = Package(
    name: "vectors",
    platforms: [.macOS(.v15)],
    targets: [
        .target(name: "HealthLogCore", path: "core", exclude: ["sources"], sources: sources),
        .executableTarget(name: "vectors", dependencies: ["HealthLogCore"], swiftSettings: [.swiftLanguageMode(.v5)]),
    ]
)
