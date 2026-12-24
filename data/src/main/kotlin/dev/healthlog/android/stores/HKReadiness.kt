package dev.healthlog.android.stores

import dev.healthlog.android.services.HealthKitBackfillWindowStorage
import dev.healthlog.android.util.UserDefaults

/**
 * Whether this phone was asked for its health data, per account. A fresh
 * install, a second phone and another account each get the question once. What
 * Health Connect answers is asked of [dev.healthlog.android.services.HealthSync].
 */
object HKReadiness {
    const val requestedKeyPrefix = "hl.healthkit.requestedAt."

    fun hasEverRequestedAuthorization(currentUserID: String?, defaults: UserDefaults): Boolean = defaults.bool(forKey = requestedKey(currentUserID))

    fun markAuthorizationRequested(currentUserID: String?, defaults: UserDefaults) = defaults.set(true, forKey = requestedKey(currentUserID))

    fun requestedKey(`for`: String?): String = requestedKeyPrefix + HealthKitBackfillWindowStorage.partitionToken(`for`)
}
