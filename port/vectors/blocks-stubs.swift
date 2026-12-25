// What the building blocks ask of the rest of the app, so blocks.sh can compile them alone.
import SwiftUI

enum ModuleAccessState { case notGranted; var offReason: String { "" } }
enum KnownServerVersion { static func isAtLeast(_: String, defaults _: UserDefaults) -> Bool { true } }
enum HealthScoreBand: String { case green, yellow, red }
enum HLError: Error { case server(Int, code: String?, message: String?), refusedWithReason(code: String, message: String?) }
@MainActor @Observable final class AppRouter { var deepLinkArrivalCount = 0 }

struct HLInfoContent {
    var title: LocalizedStringResource = "x"
    var identifier = "x"
    var isEmpty: Bool { false }
}

struct HLInfoSheet: View {
    init(content _: HLInfoContent) {}
    init(_: HLInfoContent) {}
    var body: some View { EmptyView() }
}

struct HLInfoButton: View {
    enum Style { case circle, toolbar }
    let content: HLInfoContent
    var style = Style.circle
    var accessibilityIdentifier = ""
    var body: some View { EmptyView() }
}

extension EnvironmentValues {
    @Entry var hlShellPlaceIsFront = true
    @Entry var hlInsideSheetStack = false
}

extension View { func hlSheetStack() -> some View { self } }
extension View { func matchedTileGeometry(id _: String, in _: Namespace.ID?) -> some View { self } }
