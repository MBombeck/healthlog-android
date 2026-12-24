// The world of the iOS UI tests as one file: every answer it gives to a read.
// The captures of Android stand in it, so both apps show the same person.
import Foundation
@testable import HealthLogCore

enum FixtureWorld {
    /// The language the fixtures speak, see `AppLanguage.pick` in Stubs.swift.
    nonisolated(unsafe) static var language = "en"
    /// HL_MOMENT holds the clock of the fixtures, so a world can be made for the minute of a picture.
    static let moment = ProcessInfo.processInfo.environment["HL_MOMENT"].flatMap { ISO8601DateFormatter().date(from: $0) }

    /// Asks for every line of standard input, `/api/…?query`. `{id}` stands for each id in the answer of the path before it.
    static func write(to file: String) throws {
        var asked: [String] = []
        while let line = readLine() {
            asked += line.isEmpty || line.hasPrefix("#") ? [] : expanded(line)
        }
        var answers: [String: Any] = [:], lists: [String] = []
        for question in asked {
            let (status, body) = answer(question, in: "en")
            // What the world says nothing about is an empty list or an empty object.
            if status == 200, body == "[]" { lists.append(question) }
            if status == 200, body == "[]" || body == "{}" { continue }
            let english = Recorder.json(Data(body.utf8))
            var row: [String: Any] = ["status": status, "body": english]
            for language in ["de", "ko"] {
                // As content, not as text: the fields come in another order every time.
                let translated = Recorder.json(Data(answer(question, in: language).1.utf8))
                if !(translated as AnyObject).isEqual(english as AnyObject) { row[language] = translated }
            }
            answers[question] = row
        }
        let world: [String: Any] = ["moment": wire(moment ?? Date.now), "zone": TimeZone.current.identifier, "answers": answers, "lists": lists.sorted()]
        let data = try JSONSerialization.data(withJSONObject: world, options: [.sortedKeys, .withoutEscapingSlashes])
        // One answer in a line, so a change of the world reads in a pull request.
        let text = String(decoding: data, as: UTF8.self).replacingOccurrences(of: #","/api/"#, with: ",\n\"/api/")
        try (text + "\n").write(toFile: file, atomically: true, encoding: .utf8)
        print("\(answers.count) answers, \(lists.count) empty lists, \(asked.count) questions")
    }

    private static func answer(_ question: String, in language: String) -> (Int, String) {
        self.language = language
        UserDefaults.standard.set(language, forKey: "hl.settings.language")
        let url = URLComponents(string: question)!
        let (status, body) = HermeticFixtures.response(forPath: url.path, method: "GET", query: url.queryItems ?? [])
        return (status, String(decoding: body, as: UTF8.self))
    }

    private static func expanded(_ question: String) -> [String] {
        guard let mark = question.range(of: "/{id}") else { return [question] }
        let parent = String(question[..<mark.lowerBound]), rest = String(question[mark.upperBound...])
        // A page opens one of the first rows. The measurements alone have 1,800.
        return ids(in: Recorder.json(Data(answer(parent, in: "en").1.utf8))).prefix(12).flatMap { expanded("\(parent)/\($0)\(rest)") }
    }

    /// The `id` of every row of the first list an answer holds, at most two levels down.
    private static func ids(in answer: Any, depth: Int = 0) -> [String] {
        if let rows = answer as? [[String: Any]] { return rows.compactMap { $0["id"] as? String } }
        guard depth < 3, let object = answer as? [String: Any] else { return [] }
        return object.keys.sorted().lazy.map { ids(in: object[$0]!, depth: depth + 1) }.first { !$0.isEmpty } ?? []
    }
}

extension Date {
    /// Shadows Foundation's in the fixtures, which are compiled into this program. Public, for the default arguments of the stores.
    public static var now: Date { FixtureWorld.moment ?? Date(timeIntervalSinceNow: 0) }
}
