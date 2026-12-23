package dev.healthlog.android.util

import dev.healthlog.android.services.ServerVersionInfo
import dev.healthlog.android.services.isAtLeast

/**
 * The version and the capabilities the server last reported. A fact about a
 * host, not health data. Unknown answers false to every minimum.
 */
object KnownServerVersion {
    const val defaultsKey = "hl.healthkit.serverVersion"

    fun record(info: ServerVersionInfo, defaults: UserDefaults = UserDefaults.standard) {
        defaults.set(info.version, forKey = defaultsKey)
        // The answer is the whole truth: no `features` means it has none.
        defaults.set(info.features.sorted(), forKey = capabilitiesDefaultsKey)
    }

    fun forget(defaults: UserDefaults = UserDefaults.standard) {
        defaults.removeObject(forKey = defaultsKey)
        defaults.removeObject(forKey = featuresDefaultsKey)
        defaults.removeObject(forKey = capabilitiesDefaultsKey)
    }

    /** The `features` of `GET /api/version`. */
    const val capabilitiesDefaultsKey = "hl.server.versionCapabilities"

    fun hasCapability(capability: String, defaults: UserDefaults = UserDefaults.standard): Boolean =
        capability in defaults.stringArray(forKey = capabilitiesDefaultsKey).orEmpty()

    /** The `features` of `GET /api/auth/me`. */
    const val featuresDefaultsKey = "hl.server.features"

    fun isAtLeast(minimum: String, defaults: UserDefaults = UserDefaults.standard): Boolean {
        val version = defaults.string(forKey = defaultsKey) ?: return false
        return ServerVersionInfo(version).isAtLeast(minimum)
    }
}

// omitted: SyncTrigger, SyncTriggerContext, Feature, recordFeatures, supports: what the health sync announces; it comes with the sync module
