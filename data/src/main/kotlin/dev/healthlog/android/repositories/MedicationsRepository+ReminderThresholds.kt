package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationReminderThresholds
import dev.healthlog.android.models.ReminderThresholdsResponse
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.coroutines.withContext

/** Seconds. The operator changes them rarely; coming back to the page must not ask again. */
val MedicationsRepository.Companion.reminderThresholdsFreshFor: Double
    get() = 6.0 * 60 * 60

/** Reads and keeps them. One that fails counts as asked too and changes nothing. */
suspend fun MedicationsRepository.refreshReminderThresholds(now: Instant = HLClock.now()): Unit = withContext(isolation) {
    val asked = reminderThresholdsAskedAt
    if (asked != null && now.timeIntervalSince(asked) < MedicationsRepository.reminderThresholdsFreshFor) return@withContext
    reminderThresholdsAskedAt = now
    val answer = tryOrNull { api.send(APIRequest.get<ReminderThresholdsResponse>("/api/settings/reminder-thresholds")) } ?: return@withContext
    MedicationReminderThresholds.record(answer.lateMinutes, answer.missedMinutes, defaults = capabilityDefaults)
}
