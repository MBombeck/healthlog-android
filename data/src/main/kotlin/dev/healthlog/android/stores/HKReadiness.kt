package dev.healthlog.android.stores

import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant

/**
 * Whether this phone was asked for its health data, per account. A fresh
 * install, a second phone and another account each get the question once. What
 * Health Connect answers is asked of [dev.healthlog.android.services.HealthSync].
 */
object HKReadiness {
    const val requestedKeyPrefix = "hl.healthkit.requestedAt."
    const val bannerDismissedKeyPrefix = "hl.healthkit.bannerDismissedAt."

    /** Seconds until the banner that was put off comes back. */
    const val dismissalCooldown: Double = 24 * 60 * 60.0

    fun hasEverRequestedAuthorization(currentUserID: String?, defaults: UserDefaults): Boolean = defaults.bool(forKey = requestedKey(currentUserID))

    fun markAuthorizationRequested(currentUserID: String?, defaults: UserDefaults) = defaults.set(true, forKey = requestedKey(currentUserID))

    /** "Not now" on the start page. */
    fun dismissBanner(currentUserID: String?, defaults: UserDefaults, now: Instant = HLClock.now()) =
        defaults.set(now.toEpochMilli() / 1000.0, forKey = bannerDismissedKey(currentUserID))

    /**
     * Whether the start page offers the connection. [handsOver]: the separate
     * sync app is on the phone. Whoever was asked and kept that one is connected
     * through it, and is not asked every day.
     */
    fun shouldShowDashboardBanner(currentUserID: String?, isConnected: Boolean, handsOver: Boolean, defaults: UserDefaults, now: Instant = HLClock.now()): Boolean {
        if (isConnected || handsOver && hasEverRequestedAuthorization(currentUserID, defaults)) return false
        val dismissed = defaults.double(forKey = bannerDismissedKey(currentUserID)).takeIf { it > 0 } ?: return true
        return now.timeIntervalSince(Instant.ofEpochMilli((dismissed * 1000).toLong())) >= dismissalCooldown
    }

    fun requestedKey(`for`: String?): String = requestedKeyPrefix + HealthKitBackfillWindowStorage.partitionToken(`for`)
    fun bannerDismissedKey(`for`: String?): String = bannerDismissedKeyPrefix + HealthKitBackfillWindowStorage.partitionToken(`for`)
}
