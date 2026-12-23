// Named by the fixtures, reached by no flow.
import Foundation
import HealthLogCore

enum FirstLoginSyncBanner { static let completedDefaultsKey = "" }
enum HKReadinessStore { static func clearPersisted(for _: String) {} }
enum HealthKitUpdateNotice { static func disarm() {} }
enum HLPushRelayKeys { static let host = "" }
extension AppLanguage { func pick<V>(de _: V, en: V, nl _: V, ko _: V, es _: V) -> V { en } }
