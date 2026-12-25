package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessLevel
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull

/** Where the blood pressure week shows. */
object BloodPressureWeekGate {
    /** Blood pressure on a server that lists the feature. Without the key nothing is drawn and nothing is asked. */
    fun isOpen(kind: MetricKind, featureKeys: String?): Boolean = kind == MetricKind.bloodPressure && ServerFeatureKeys.isOpen(ServerFeatureKey.bloodPressureWeek, stored = featureKeys)

    /** Starting and ending take the right to manage the record. */
    fun mayChange(active: AccountAccessEntry?): Boolean = active == null || active.level == AccountAccessLevel.manage && mayLog(active)

    /** Logging a reading takes the right to write them. */
    fun mayLog(active: AccountAccessEntry?): Boolean = active?.allows(section = AccountAccessSection.measurements, write = true) ?: true
}

/** The second reading after a saved one, for the form that logs. */
object BloodPressureWeekFollowUp {
    /** The longest the sheet waits for the answer before it closes as usual. */
    val patience: Duration = 1.seconds

    /** Whether a week has begun and still runs. No answer reads as none: the page of the metric still names the second reading. */
    suspend fun isRunning(service: BloodPressureWeekServing): Boolean = answer(service)?.currentDay != null

    /** The step the server names once the reading is saved. Null: no week, the pair is complete, or no answer in time. */
    suspend fun step(from: BloodPressureWeekServing, now: () -> Instant, patience: Duration = this.patience): BloodPressureWeek.NextStep? =
        withTimeoutOrNull(patience) { answer(from) }?.dueStep(at = now())

    private suspend fun answer(service: BloodPressureWeekServing): BloodPressureWeek? = try {
        service.current()
    } catch (_: HLError) {
        null
    }

    /**
     * The time a second reading is filed under: the moment of its save while the
     * person left the time alone, else the time they set. Set to the second of
     * the [first] one it follows it by a second, or both would be one reading.
     */
    fun recordedAt(chosen: Instant, prefilled: Instant?, first: Instant? = null, now: Instant): Instant = when {
        chosen == prefilled -> now
        first == null || first.epochSecond != chosen.epochSecond -> chosen
        else -> chosen.addingTimeInterval(1.0)
    }
}

// inlined: BloodPressureWeekModel, BloodPressureWeekStartResult: bloodpressureweek/BloodPressureWeekModel.kt
// inlined: fixTime: MeasureSheetView.fixReadingTime
