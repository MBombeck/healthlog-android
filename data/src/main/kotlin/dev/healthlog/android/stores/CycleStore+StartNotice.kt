package dev.healthlog.android.stores

import dev.healthlog.android.models.cycle.CycleDayLogDTO
import dev.healthlog.android.models.cycle.CycleDayLogPatch
import dev.healthlog.android.models.cycle.CycleStartNotice

/** An edit can give a merged start back; then there is a sentence about it. */
internal suspend fun CycleStore.updateDayLogNotingStarts(id: String, patch: CycleDayLogPatch): CycleDayLogDTO {
    val result = repository.updateDayLogReportingStarts(id, patch)
    CycleStartNotice.restored(result.restored)?.let { startNotice = it }
    return result.dayLog
}

fun CycleStore.dismissStartNotice() {
    startNotice = null
}
