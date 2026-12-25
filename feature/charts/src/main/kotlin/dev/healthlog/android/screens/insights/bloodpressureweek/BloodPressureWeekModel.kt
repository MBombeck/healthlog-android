package dev.healthlog.android.screens.insights.bloodpressureweek

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.BloodPressureWeekStart
import dev.healthlog.android.repositories.BloodPressureWeekRepository
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.DataChangeEpoch
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import kotlinx.coroutines.CancellationException

enum class BloodPressureWeekStartResult {
    /** A week runs, the new one or the one that ran already. */
    runs,

    /** The server refused it. The next try needs a key of its own. */
    refused,

    /** No answer or a broken one: the same try may be sent again. */
    failed,
}

/** The way into a week of blood pressure at home. */
class BloodPressureWeekModel {
    var week: BloodPressureWeek? by mutableStateOf(null)
        private set
    var isChanging by mutableStateOf(false)
        private set
    private var revision = 0

    /** True when an answer came, or one that says there is nothing to ask again. */
    suspend fun load(from: BloodPressureWeekServing): Boolean {
        val started = revision
        return try {
            val answer = from.current()
            if (started == revision) week = answer?.takeIf { it.isShown }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            LoadFreshness.arrived(despite = error)
        }
    }

    suspend fun start(start: BloodPressureWeekStart, idempotencyKey: IdempotencyKey, with: BloodPressureWeekServing): BloodPressureWeekStartResult {
        if (isChanging) return BloodPressureWeekStartResult.failed
        isChanging = true
        try {
            val answer = with.start(start, idempotencyKey)
            revision += 1
            DataChangeEpoch.bump()
            week = answer?.takeIf { it.isShown }
            load(from = with)
            return BloodPressureWeekStartResult.runs
        } catch (error: HLError) {
            if ((error as? HLError.Server)?.code != BloodPressureWeekRepository.alreadyActiveCode) {
                return if (CreateAttempt.isRefusal(error)) BloodPressureWeekStartResult.refused else BloodPressureWeekStartResult.failed
            }
            // One runs already, started somewhere else.
            load(from = with)
            return if (week?.status == BloodPressureWeek.Status.active) BloodPressureWeekStartResult.runs else BloodPressureWeekStartResult.refused
        } finally {
            isChanging = false
        }
    }
}
// omitted: BloodPressureWeekGate, end, endFailed, canStart, clear, BloodPressureWeekFollowUp: they serve the card of the running week on the page of the blood pressure, which is not here yet
// inlined: show, code: inside load and start
