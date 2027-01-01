package dev.healthlog.android.services

import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.hostName

/** The configured server as a value, so a page never reads the Keychain while it draws. */
data class ConfiguredServerSnapshot(val baseURL: URL?) {
    val host: String?
        get() = baseURL?.hostName

    val region: AppEnvironment.ServerRegion?
        get() = baseURL?.let { AppEnvironment.inferRegion(it) }

    /** The policy of this instance, not of somebody else's. */
    val privacyPolicyURL: URL?
        get() = baseURL?.appendingPathComponent("privacy")

    val accountSecurityURL: URL?
        get() = baseURL?.appendingPathComponent("settings/security")

    /** Where a guardian opens and edits the profiles in their care, which the app cannot switch to. */
    val managedProfilesURL: URL?
        get() = baseURL?.appendingPathComponent("settings/access")

    val supportsPasskeys: Boolean
        get() = AppEnvironment.supportsPasskeys(host)

    /** Whether the sign-in goes through the browser: a server of one's own that this build is not associated with. */
    val prefersWebHandoff: Boolean
        get() = baseURL != null && region == AppEnvironment.ServerRegion.selfHosted && !supportsPasskeys

    companion object {
        val unconfigured = ConfiguredServerSnapshot(baseURL = null)

        val bundleFallback: ConfiguredServerSnapshot
            get() = ConfiguredServerSnapshot(AppEnvironment.loadFromBundle().baseURL)

        /** Reads the Keychain. Not for a page. */
        fun resolve(keychain: KeychainStoring?): ConfiguredServerSnapshot {
            if (keychain == null) return bundleFallback
            return ConfiguredServerSnapshot(AppEnvironment.currentBaseURL(keychain) ?: bundleFallback.baseURL)
        }
    }
}

// omitted: configuredServer: an extension of AppContainer, stands there
