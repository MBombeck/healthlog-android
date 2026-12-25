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

/** The week of the open blood pressure page: read, started and ended. */
class BloodPressureWeekModel {
    var week: BloodPressureWeek? by mutableStateOf(null)
        private set
    var isChanging by mutableStateOf(false)
        private set

    /** The last attempt to end the week did not go through. */
    var endFailed by mutableStateOf(false)
        private set

    /** Moves with every write, so a read that began before it cannot put the old week back. */
    private var revision = 0

    /** A new week can start: none runs. */
    val canStart: Boolean
        get() = week?.status != BloodPressureWeek.Status.active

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
            endFailed = false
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

    /** Ends the running week. The readings stay; the week is read again. */
    suspend fun end(with: BloodPressureWeekServing) {
        val running = week
        if (isChanging || running?.status != BloodPressureWeek.Status.active) return
        isChanging = true
        try {
            with.end(id = running.id)
            revision += 1
            endFailed = false
            week = null
            load(from = with)
        } catch (error: HLError) {
            // Ended already, somewhere else.
            endFailed = if ((error as? HLError.Server)?.code in setOf(BloodPressureWeekRepository.notActiveCode, BloodPressureWeekRepository.notFoundCode)) {
                revision += 1
                !load(from = with)
            } else {
                true
            }
        } finally {
            isChanging = false
        }
    }

    /** The feature went away, on another server for one: nothing shows. */
    fun clear() {
        revision += 1
        week = null
        endFailed = false
    }
}
// inlined: show, code: inside load and start
// inlined: isAlreadyActive: start and end above compare the code of the refusal
