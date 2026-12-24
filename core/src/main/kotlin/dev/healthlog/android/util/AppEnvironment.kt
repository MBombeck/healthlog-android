package dev.healthlog.android.util

import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.KeychainStoring

class AppEnvironment(
    /** The address of the server, or null while none is set up. The app brings no server along. */
    val baseURL: URL?,
    cfAccessClientID: String? = null,
    cfAccessClientToken: String? = null,
    accessHeaders: List<ServerAccessHeader> = emptyList(),
    val bundleID: String,
    val appVersion: String,
    val buildNumber: String,
    /**
     * The key store could not be read when this was resolved. [baseURL] then
     * says nothing about whether an address is stored.
     */
    val isAddressSealed: Boolean = false,
) {
    /**
     * Whether the app has to ask for an address: none is stored. "Not readable
     * yet" is not "none", and asking then would offer to replace one that is there.
     */
    val lacksServerAddress: Boolean
        get() = baseURL == null && !isAddressSealed

    val cfAccessClientID: String? = cfAccessClientID?.nilIfEmpty
    val cfAccessClientToken: String? = cfAccessClientToken?.nilIfEmpty

    /** Every extra header of a request to the server: the pair of the build, overlaid by what the user stored. */
    val accessHeaders: List<ServerAccessHeader> = mergedAccessHeaders(this.cfAccessClientID, this.cfAccessClientToken, stored = accessHeaders)

    val isServerConfigured: Boolean
        get() = baseURL != null

    fun applyAccessHeaders(to: URLRequest) = ServerAccessHeaders.apply(accessHeaders, to)

    /** The address and the rest stay, so editing a header is never a change of the host. */
    fun replacingStoredAccessHeaders(stored: List<ServerAccessHeader>): AppEnvironment =
        AppEnvironment(baseURL, cfAccessClientID, cfAccessClientToken, stored, bundleID, appVersion, buildNumber, isAddressSealed)

    sealed class URLValidationError : Exception() {
        data object Empty : URLValidationError() { private fun readResolve(): Any = Empty }
        data object Malformed : URLValidationError() { private fun readResolve(): Any = Malformed }
        data object MissingHost : URLValidationError() { private fun readResolve(): Any = MissingHost }

        /** Anything but https. A debug build takes http for work on a local server. */
        data object InsecureScheme : URLValidationError() { private fun readResolve(): Any = InsecureScheme }
    }

    enum class ServerRegion(override val rawValue: String) : RawRepresentable {
        demo("demo"),
        selfHosted("selfHosted"),
    }

    companion object {
        /** The pair of the build goes first; a stored header of the same name, compared without case, replaces it. */
        internal fun mergedAccessHeaders(
            cfAccessClientID: String?,
            cfAccessClientToken: String?,
            stored: List<ServerAccessHeader>,
        ): List<ServerAccessHeader> {
            val names = ServerAccessHeaders.Preset.cloudflareAccess.headerNames
            val merged = mutableListOf<ServerAccessHeader>()
            if (cfAccessClientID != null) merged += ServerAccessHeader(names[0], cfAccessClientID)
            if (cfAccessClientToken != null) merged += ServerAccessHeader(names[1], cfAccessClientToken)
            for (header in stored) {
                merged.removeAll { it.name.equals(header.name, ignoreCase = true) }
                merged += header
            }
            return merged
        }

        /** Hosts retired from distributed builds, as SHA-256. Empty today. */
        val retiredServerHostFingerprints: Set<String> = emptySet()

        fun loadFromBundle(bundle: Bundle = Bundle.main): AppEnvironment {
            val info = bundle.infoDictionary
            val cfDict = info["CFAccess"] as? Map<*, *>
            return AppEnvironment(
                baseURL = (info["HLBaseURL"] as? String)?.nilIfEmpty?.let(::url),
                cfAccessClientID = cfDict?.get("ClientID") as? String,
                cfAccessClientToken = (cfDict?.get("ClientSecret") ?: cfDict?.get("ClientToken")) as? String,
                bundleID = bundle.bundleIdentifier ?: "dev.healthlog.app",
                appVersion = info["CFBundleShortVersionString"] as? String ?: "0.0.0",
                buildNumber = info["CFBundleVersion"] as? String ?: "0",
            )
        }

        /** What the build says, overlaid by the address the user stored during the first setup. */
        fun resolve(
            keychain: KeychainStoring,
            bundle: Bundle = Bundle.main,
            retiredServerHostFingerprints: Set<String> = AppEnvironment.retiredServerHostFingerprints,
        ): AppEnvironment {
            // Proxy headers count with or without a stored address.
            val bundled = loadFromBundle(bundle)
            val stored = keychain.readData(KeychainKey.serverURL)
            val bundleEnv = AppEnvironment(
                baseURL = bundled.baseURL,
                cfAccessClientID = bundled.cfAccessClientID,
                cfAccessClientToken = bundled.cfAccessClientToken,
                accessHeaders = ServerAccessHeaders.load(keychain),
                bundleID = bundled.bundleID,
                appVersion = bundled.appVersion,
                buildNumber = bundled.buildNumber,
                isAddressSealed = stored is KeychainRead.Unavailable,
            )
            val trimmed = (stored as? KeychainRead.Found)?.data?.utf8()?.nilIfEmpty ?: return bundleEnv
            val overrideURL = url(trimmed) ?: return bundleEnv
            val host = overrideURL.hostName?.lowercase() ?: return bundleEnv
            val fingerprint = hostFingerprint(host)
            val explicitlyConfirmed = keychain.getString(KeychainKey.serverURLExplicitHostFingerprint) == fingerprint
            if (fingerprint in retiredServerHostFingerprints && !explicitlyConfirmed) {
                // Provenance first, so a partial failure cannot turn an old
                // value into a confirmed one later.
                tryOrNull { keychain.remove(KeychainKey.serverURLExplicitHostFingerprint) }
                tryOrNull { keychain.remove(KeychainKey.serverURL) }
                return bundleEnv
            }
            return AppEnvironment(
                baseURL = overrideURL,
                cfAccessClientID = bundleEnv.cfAccessClientID,
                cfAccessClientToken = bundleEnv.cfAccessClientToken,
                accessHeaders = bundleEnv.accessHeaders,
                bundleID = bundleEnv.bundleID,
                appVersion = bundleEnv.appVersion,
                buildNumber = bundleEnv.buildNumber,
            )
        }

        private fun hostFingerprint(host: String): String = sha256Hex(host)

        /** Checks an address as typed. Puts `https://` in front when there is no scheme. */
        fun validate(serverURLString: String): URL {
            val trimmed = serverURLString.nilIfEmpty ?: throw URLValidationError.Empty
            val canonical = if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) trimmed else "https://$trimmed"
            val url = url(canonical) ?: throw URLValidationError.Malformed
            if (url.hostName == null) throw URLValidationError.MissingHost
            // A password must not cross the wire in clear text.
            if (!Bundle.main.isDebug && url.scheme?.lowercase() != "https") throw URLValidationError.InsecureScheme
            return url
        }

        fun currentBaseURL(keychain: KeychainStoring, bundle: Bundle = Bundle.main): URL? = resolve(keychain, bundle).baseURL

        fun inferRegion(url: URL): ServerRegion {
            val host = url.hostName?.lowercase() ?: return ServerRegion.selfHosted
            return if (host == "demo.healthlog.dev" || host.endsWith(".healthlog.dev")) ServerRegion.demo else ServerRegion.selfHosted
        }

        /** The hosts this build is associated with. Passkeys work for those only. */
        fun passkeyRelyingPartyHosts(bundle: Bundle = Bundle.main): List<String> = bundle.strings("HLPasskeyRelyingPartyHosts").orEmpty()

        fun supportsPasskeys(host: String?, relyingPartyHosts: List<String> = passkeyRelyingPartyHosts()): Boolean {
            val name = host?.lowercase()?.nilIfEmpty ?: return false
            return relyingPartyHosts.mapNotNull { it.lowercase().nilIfEmpty }.any { entry ->
                if (entry.startsWith("*.")) {
                    // `*.example.com` covers `a.example.com`, not the apex and not `evilexample.com`.
                    val suffix = entry.drop(2)
                    suffix.isNotEmpty() && name.endsWith(".$suffix")
                } else {
                    name == entry
                }
            }
        }

        /** Stores the address of the server, or removes it. The caller builds the environment and the client anew. */
        fun setCustomBaseURL(url: URL?, keychain: KeychainStoring) {
            if (url == null) {
                try {
                    keychain.remove(KeychainKey.serverURLExplicitHostFingerprint)
                    keychain.remove(KeychainKey.serverURL)
                } catch (error: Exception) {
                    tryOrNull { keychain.remove(KeychainKey.serverURLExplicitHostFingerprint) }
                    throw error
                }
                return
            }
            try {
                keychain.setString(url.absoluteString, KeychainKey.serverURL)
                val host = url.hostName?.lowercase()
                if (host != null) {
                    keychain.setString(hostFingerprint(host), KeychainKey.serverURLExplicitHostFingerprint)
                } else {
                    keychain.remove(KeychainKey.serverURLExplicitHostFingerprint)
                }
            } catch (error: Exception) {
                // An address without its provenance would be a mismatch. Clear both.
                tryOrNull { keychain.remove(KeychainKey.serverURLExplicitHostFingerprint) }
                tryOrNull { keychain.remove(KeychainKey.serverURL) }
                throw error
            }
        }
    }
}

/** Trimmed, or null when nothing is left. */
val String.nilIfEmpty: String?
    get() = trimmingWhitespacesAndNewlines().ifEmpty { null }
