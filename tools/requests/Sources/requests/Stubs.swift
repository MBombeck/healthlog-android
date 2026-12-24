// Named by the fixtures and the stores, reached by no flow or without an effect here.
import Foundation
@testable import HealthLogCore

enum FirstLoginSyncBanner { static let completedDefaultsKey = "" }
enum HKReadinessStore { static func clearPersisted(for _: String) {} }
enum HealthKitUpdateNotice { static func disarm() {} }
enum HLPushRelayKeys { static let host = "" }
extension AppLanguage { func pick<V>(de _: V, en: V, nl _: V, ko _: V, es _: V, ru _: V, zh _: V? = nil) -> V { en } }
enum InsightsMetricStatusDescriptor { static let bmiTargetType = "BMI" }

/// What the stores call on the container: alarms and reminders, of which there are none here.
enum AppContainer {
    static func reconcileCriticalAlarms(medications: [Medication], alarmEnabled _: (String) -> Bool, resolvedSlots _: [MedicationReminderCompletion.ResolvedSlot], accountTimeZone _: TimeZone, onSchedulingFailures _: @escaping @MainActor (Set<String>) -> Void) -> [Medication] { medications }
}

enum MeasurementsStore {
    static func backfillPartitionToken(for owner: String) -> String { owner }
}

@MainActor
protocol LogoutClearable: AnyObject { func clearOnLogout() }

/// Not the one of Foundation.
public typealias Measurement = HealthLogCore.Measurement
protocol HLRangeOption {}
enum BloodPressureTimeOfDaySection { static func name(_ part: BloodPressureTimeOfDay.Part) -> String { part.rawValue } }
