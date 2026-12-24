import Foundation
@testable import HealthLogCore

/// Everything a value holds, one line for each: "asks[0].kind" is "WEIGHT". A
/// property is named as in the source, an enum by its raw value or its case.
/// `Tell.kt` says the same about the value of Kotlin.
func tell(_ value: Any, _ path: String, into told: inout [String: String]) {
    if let date = value as? Date { told[path] = moment(date); return }
    if let url = value as? URL { told[path] = url.absoluteString; return }
    if let worded = value as? any Worded { told[path] = worded.rawValue; return }
    if let raw = value as? any RawRepresentable { return tell(raw.rawValue, path, into: &told) }
    let mirror = Mirror(reflecting: value)
    switch mirror.displayStyle {
    case .optional:
        if let some = mirror.children.first { tell(some.value, path, into: &told) } else { told[path] = "nil" }
    case .collection:
        if mirror.children.isEmpty { told[path] = "[]" }
        for (index, child) in mirror.children.enumerated() { tell(child.value, "\(path)[\(index)]", into: &told) }
    case .set:
        told[path] = mirror.children.map { word($0.value) }.sorted().joined(separator: ",")
    case .dictionary:
        if mirror.children.isEmpty { told[path] = "[]" }
        for child in mirror.children {
            let pair = Array(Mirror(reflecting: child.value).children)
            tell(pair[1].value, "\(path)[\(word(pair[0].value))]", into: &told)
        }
    case .struct where !mirror.children.isEmpty, .class:
        for child in mirror.children { tell(child.value, path.isEmpty ? child.label! : "\(path).\(child.label!)", into: &told) }
    case .enum where !mirror.children.isEmpty:
        let child = mirror.children.first!
        told[path] = child.label!
        let inner = Mirror(reflecting: child.value)
        if inner.displayStyle == .tuple {
            for (index, part) in inner.children.enumerated() { tell(part.value, "\(path)#\(index)", into: &told) }
        } else { tell(child.value, "\(path)#0", into: &told) }
    default: told[path] = "\(value)"
    }
}

/// The enums with a case for a word they do not know.
protocol Worded { var rawValue: String { get } }
extension DashboardBriefingState: Worded {}
extension HealthScoreConfidenceBand: Worded {}
extension HealthScorePillar: Worded {}
extension HealthScoreDeltaReason: Worded {}
extension HealthScoreBreadthReason: Worded {}

func word(_ value: Any) -> String {
    if let worded = value as? any Worded { return worded.rawValue }
    if let raw = value as? any RawRepresentable { return word(raw.rawValue) }
    return "\(value)"
}

func moment(_ date: Date) -> String { ISO8601DateFormatter().string(from: date) }

/// `Recorder` falls back to the world of the UI tests. The flows here name every answer.
enum HermeticFixtures {
    static func response(forPath _: String, method _: String, query _: [URLQueryItem]) -> (Int, Data) { (599, Data()) }
}
