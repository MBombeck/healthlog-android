package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.observed

/** The guided week on the page of the blood pressure. Without the key of the server nothing is drawn and nothing is asked. */
internal val InsightsMetricScreenState.bloodPressureWeekOpen: Boolean
    get() = services.container != null && BloodPressureWeekGate.isOpen(kind, ServerFeatureKeys.observed.value)

/** The record the page reads, null for the own one. */
private val InsightsMetricScreenState.activeRecordAccess: AccountAccessEntry?
    get() = (services.container?.authStore?.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess?.active

internal val InsightsMetricScreenState.mayChangeBloodPressureWeek: Boolean
    get() = BloodPressureWeekGate.mayChange(activeRecordAccess)

internal val InsightsMetricScreenState.mayLogBloodPressure: Boolean
    get() = BloodPressureWeekGate.mayLog(activeRecordAccess)

internal suspend fun InsightsMetricScreenState.loadBloodPressureWeek(): Boolean {
    if (!bloodPressureWeekOpen) {
        bloodPressureWeek.clear()
        return true
    }
    return bloodPressureWeek.load(from = services.container?.overview?.bloodPressureWeekRepo ?: return true)
}
