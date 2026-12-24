// overview <cases.json> <CrisisGatePrompts.jsonl> <answers.json> <directory of the vectors> <directory of the flows>
import Foundation

let arguments = ProcessInfo.processInfo.arguments

func write(_ value: Any, to path: String) throws {
    let data = try JSONSerialization.data(withJSONObject: value, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    try (data + Data("\n".utf8)).write(to: URL(fileURLWithPath: path))
}

UserDefaults.standard.set("en", forKey: "hl.settings.language")
answers = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: arguments[3]))) as! [String: Any]
try write(["cases": decoded(from: arguments[1])], to: arguments[4] + "/models.json")
try write(["cases": crisis(from: arguments[2])], to: arguments[4] + "/crisis.json")
try await homeFlows()
try await insightsFlows()
try await coachFlows()
try await recordFlows()
for flow in flows { try write(flow, to: arguments[5] + "/\(flow["flow"]!).json") }
