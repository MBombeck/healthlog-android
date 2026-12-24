// Expected values for the Kotlin tests, computed by the iOS app's own code.
// Every row holds its input and the answer, so the Kotlin side needs nothing else.
import Foundation

let arguments = CommandLine.arguments
if arguments.count > 2, arguments[1] == "language" {
    // Started by the lines below: the formats that read the language of the process.
    print(json(languageRows(arguments[2])))
    exit(0)
}

let target = URL(fileURLWithPath: arguments.count > 1 ? arguments[1] : "values", isDirectory: true)
write("doses", doseRows())
write("windows", windowRows())
write("slots", slotRows())
write("cards", cardRows())
write("ledger", ledgerRows())
write("charts", chartRows())
write("decoders", decoderRows())
write("formats", formatRows())
write("form", formRows())
write("cycle", cycleRows())
write("checks", checkRows())
write("mood", moodRows())

/// One file: groups of rows, a row per line, so a change shows as the lines it is.
func write(_ name: String, _ groups: [(String, [Row])]) {
    let body = groups.map { group, rows in
        "\"\(group)\": [\n" + rows.map(json).joined(separator: ",\n") + "\n]"
    }.joined(separator: ",\n")
    try! "{\n\(body)\n}\n".write(to: target.appendingPathComponent("\(name).json"), atomically: true, encoding: .utf8)
    print(name, groups.map { "\($0) \($1.count)" }.joined(separator: ", "))
}
