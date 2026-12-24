import Foundation
@testable import HealthLogCore

/// What the models of iOS make of the JSON in `cases.json`: every property of
/// the value, and what it writes again. A text it refuses is a vector too.
struct Reader { let name: String, read: (Data) throws -> Any }

func reader<T: Decodable>(_ type: T.Type) -> Reader {
    Reader(name: "\(type)") { try JSONDecoder.hlDefault.decode(type, from: $0) }
}

func decoded(from file: String) throws -> [[String: Any]] {
    let cases = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: file))) as! [[String: Any]]
    let byName = Dictionary(uniqueKeysWithValues: readers.map { ($0.name, $0) })
    return try cases.compactMap { row in
        guard let reader = byName[row["type"] as! String] else { return nil }
        let data = try JSONSerialization.data(withJSONObject: row["json"]!, options: [.sortedKeys, .withoutEscapingSlashes])
        var out: [String: Any] = ["type": reader.name, "json": row["json"]!]
        guard let value = try? reader.read(data) else { return out }
        var told: [String: String] = [:]
        tell(value, "", into: &told)
        out["told"] = told
        if let writable = value as? any Encodable, let again = try? JSONEncoder.hlDefault.encode(writable) {
            out["written"] = try JSONSerialization.jsonObject(with: again, options: .fragmentsAllowed)
        }
        return out
    }
}

/// What the emergency gate of the coach says to each prompt of the iOS tests.
func crisis(from file: String) throws -> [[String: Any]] {
    try String(contentsOfFile: file, encoding: .utf8).split(separator: "\n").map { line in
        var row = try JSONSerialization.jsonObject(with: Data(line.utf8)) as! [String: Any]
        var told: [String: String] = [:]
        if let match = CrisisGate.evaluate(row["text"] as! String) { tell(match, "", into: &told) }
        row = row.filter { $0.key == "text" }
        row["told"] = told
        return row
    }
}
