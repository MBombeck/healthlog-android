package dev.healthlog.android.services

import dev.healthlog.android.util.Bundle
import java.util.Base64

/**
 * Pins of the public key, set by whoever builds the app for their own server.
 * The shipped build has none: its servers belong to the people who run them.
 *
 * OkHttp compares the keys. It does so after the ordinary check of the
 * certificate chain, never in place of it.
 */
data class CertificatePinner(
    /** SHA-256 of the SubjectPublicKeyInfo, in Base64. */
    val pinnedSPKIHashes: Set<String> = emptySet(),
    /** `example.com` stands for itself and everything below it, not for `evilexample.com`. */
    val pinnedHostSuffixes: List<String> = defaultPinnedHostSuffixes,
) {
    constructor(fromBundle: Bundle) : this(
        pinnedSPKIHashes = fromBundle.strings("HLPinnedSPKIHashes").orEmpty().toSet(),
        pinnedHostSuffixes = resolvePinnedHostSuffixes(fromInfoDictionary = fromBundle.infoDictionary),
    )

    fun isPinnedHost(host: String): Boolean {
        val name = host.lowercase()
        return pinnedHostSuffixes.map { it.lowercase() }.any { it.isNotEmpty() && (name == it || name.endsWith(".$it")) }
    }

    val isEnabled: Boolean
        get() = pinnedSPKIHashes.isNotEmpty()

    /** Catches a pasted hash of the wrong thing or with a line break in it. */
    val pinsAreWellFormed: Boolean
        get() = pinnedSPKIHashes.isNotEmpty() && pinnedSPKIHashes.all { pin ->
            try {
                Base64.getDecoder().decode(pin).size == spkiHashByteCount
            } catch (_: IllegalArgumentException) {
                false
            }
        }

    /** One pin is not enough: a new certificate would lock everybody out. */
    val meetsProductionPinPolicy: Boolean
        get() = pinnedSPKIHashes.size >= minimumProductionPinCount && pinsAreWellFormed

    /** Whether this build means to pin. */
    val declaresPinning: Boolean
        get() = pinnedSPKIHashes.isNotEmpty() || pinnedHostSuffixes.isNotEmpty()

    /** No pins at all is fine, half of them is not. */
    val pinConfigurationIsValid: Boolean
        get() = !declaresPinning || (pinnedHostSuffixes.isNotEmpty() && meetsProductionPinPolicy)

    /** The same rule in the form OkHttp checks. */
    internal fun okHttpPinner(): okhttp3.CertificatePinner {
        val builder = okhttp3.CertificatePinner.Builder()
        for (suffix in pinnedHostSuffixes.filter { it.isNotEmpty() }) {
            for (hash in pinnedSPKIHashes) {
                builder.add(suffix.lowercase(), "sha256/$hash")
                builder.add("**.${suffix.lowercase()}", "sha256/$hash")
            }
        }
        return builder.build()
    }

    companion object {
        const val minimumProductionPinCount = 2
        const val spkiHashByteCount = 32
        val defaultPinnedHostSuffixes: List<String> = emptyList()

        internal fun resolvePinnedHostSuffixes(fromInfoDictionary: Map<String, Any>?): List<String> =
            (fromInfoDictionary?.get("HLPinnedHosts") as? List<*>)?.filterIsInstance<String>()?.ifEmpty { null } ?: defaultPinnedHostSuffixes
    }
}

// omitted: validate, lookup: OkHttp reads the key of the certificate and compares it
