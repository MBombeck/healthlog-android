// For the UI tests of the iOS app: writes the tree of the screen beside its
// picture, in the form port/reference.py reads. Call it from `shot(_:)`.
import XCTest

@MainActor
enum CaptureTree {
    static func write(_ app: XCUIApplication, name: String, to folder: URL, textSize: String) throws {
        let screen: [String: Any] = [
            "name": name,
            "moment": ISO8601DateFormatter().string(from: .now),
            "textSize": textSize,
            "width": app.frame.width,
            "height": app.frame.height,
            "elements": [try node(app.snapshot())]
        ]
        let data = try JSONSerialization.data(withJSONObject: screen, options: [.sortedKeys, .prettyPrinted])
        try data.write(to: folder.appendingPathComponent("\(name).json"))
    }

    private static func node(_ element: any XCUIElementSnapshot) throws -> [String: Any] {
        [
            "id": element.identifier,
            "role": element.elementType.rawValue,
            "label": element.label,
            "value": element.value.map { "\($0)" } ?? "",
            "frame": [element.frame.minX, element.frame.minY, element.frame.width, element.frame.height].map { $0.isFinite ? $0 : 0 },
            "enabled": element.isEnabled,
            "selected": element.isSelected,
            "children": try element.children.map(node)
        ]
    }
}
