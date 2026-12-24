package dev.healthlog.android.stores

import dev.healthlog.android.models.cycle.CycleVerdictDTO
import dev.healthlog.android.models.cycle.CycleVerdictSnapshot
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** Shows the server's verdict and keeps it for the time without a network. */
internal suspend fun CycleStore.applyServerVerdict(dto: CycleVerdictDTO?, generatedAt: Instant?) {
    if (dto == null) return publishVerdict(null, restored = false)
    // Not when it arrived: an answer from the cache is older than that.
    val snapshot = CycleVerdictSnapshot(dto, asOf = generatedAt ?: HLClock.now())
    publishVerdict(snapshot, restored = false)
    repository.persistVerdict(snapshot)
}

/** The last one, as long as it can still be true. */
internal suspend fun CycleStore.restoreStoredVerdict() {
    val candidate = (verdict ?: repository.storedVerdict())?.takeIf { it.isShowable() }
    publishVerdict(candidate, restored = candidate != null)
}
