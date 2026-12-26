package dev.healthlog.android.stores

import dev.healthlog.android.util.HLClock
import java.time.ZoneId

/**
 * A reminder is planned in the zone of its day, so another zone means planning
 * again. iOS listens for `NSSystemTimeZoneDidChange`; the app calls the
 * function this answers when Android sends `ACTION_TIMEZONE_CHANGED`.
 */
fun MedicationsStore.startObservingSystemTimeZoneChanges(currentTimeZone: () -> ZoneId = { HLClock.deviceZone() }): () -> Unit {
    val memo = SystemTimeZoneMemo(currentTimeZone())
    return { if (memo.isChange(to = currentTimeZone())) reconcileSpeziSchedulerIfAvailable() }
}

private class SystemTimeZoneMemo(private var zone: ZoneId) {
    fun isChange(to: ZoneId): Boolean {
        if (to.id == zone.id) return false
        zone = to
        return true
    }
}
