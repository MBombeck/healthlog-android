package dev.healthlog.android.services

import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.widgetshared.MedicationCapabilities
import dev.healthlog.android.widgetshared.MedicationCapability
import java.time.Instant
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** The answer of `GET /api/version`. */
@Serializable(with = ServerVersionInfo.Serializer::class)
data class ServerVersionInfo(
    val version: String,
    /** Null on a development server. */
    val buildSha: String? = null,
    val builtAt: String? = null,
    /** What this server can do. Empty on an older one, which has none of it. */
    val features: List<String> = emptyList(),
) {
    val medicationCapabilities: Set<MedicationCapability>
        get() = MedicationCapabilities.flags(inFeatures = features)

    internal object Serializer : HandWrittenCodable<ServerVersionInfo>("ServerVersionInfo") {
        override fun init(c: KeyedDecodingContainer) = ServerVersionInfo(
            version = c.decode<String>("version"),
            buildSha = c.decodeIfPresent<String>("buildSha"),
            builtAt = c.decodeIfPresent<String>("builtAt"),
            features = tryOrNull { c.decodeIfPresent<List<String>>("features") } ?: emptyList(),
        )
    }

    companion object {
        /** "1.32.9" as numbers, up to the first part that is none. A leading `v` is fine. */
        internal fun components(raw: String): List<Int> {
            val out = mutableListOf<Int>()
            for (part in raw.removePrefix("v").splitOmittingEmpty('.')) {
                out += part.takeWhile { it.isDigit() }.toIntOrNull() ?: break
            }
            return out
        }
    }
}

/** Part by part, so 1.32.9 is at least 1.9.0. A version that cannot be read is at least nothing. */
fun ServerVersionInfo.isAtLeast(target: String): Boolean {
    val lhs = ServerVersionInfo.components(version)
    val rhs = ServerVersionInfo.components(target)
    if (lhs.isEmpty()) return false
    for (i in 0 until maxOf(lhs.size, rhs.size)) {
        val l = lhs.getOrElse(i) { 0 }
        val r = rhs.getOrElse(i) { 0 }
        if (l != r) return l > r
    }
    return true
}

object TwoFactorManagement {
    const val minimumServerVersion = "1.32.3"
    fun isAvailable(on: ServerVersionInfo): Boolean = on.isAtLeast(minimumServerVersion)
}

/** The sign-in in the browser with PKCE: `/api/auth/native/login`, then `/token`. */
object WebHandoffLogin {
    const val minimumServerVersion = "1.32.11"
    fun isAvailable(on: ServerVersionInfo): Boolean = on.isAtLeast(minimumServerVersion)
}

object SignOutEverywhereElse {
    /** From here on the device that asks stays signed in. */
    const val minimumServerVersion = "1.38.11"
    fun sparesThisDevice(on: ServerVersionInfo): Boolean = on.isAtLeast(minimumServerVersion)

    /** From here on it also ends connections, API tokens and share links. */
    const val endsConnectionsMinimumServerVersion = "1.39.3"
    fun endsConnectionsAndLinks(on: ServerVersionInfo): Boolean = on.isAtLeast(endsConnectionsMinimumServerVersion)
}

/** The dose state the server resolved for today's intakes. */
object MedicationServerResolvedSlots {
    fun isAvailable(defaults: UserDefaults = UserDefaults.standard): Boolean =
        MedicationCapabilities.isOpen(MedicationCapability.doseState, defaults = defaults)

    /** Null when the server says nothing about this slot; the app then grades it itself. */
    fun serverOverdue(medicationId: String, slot: Instant, intakes: List<MedicationIntake>, now: Instant, enabled: Boolean): Boolean? {
        if (!enabled) return null
        val row = intakes.firstOrNull {
            it.medicationId == medicationId &&
                abs((it.doseState?.slotInstant ?: it.scheduledAt).timeIntervalSince(slot)) < 60 &&
                it.doseState != null
        }
        return row?.doseState?.isOverdue
    }
}

object MedicationSlotMaterialization {
    /** From here on the server itself creates a row for each of today's doses. */
    const val minimumServerVersion = "1.8.1"
    fun isAvailable(on: ServerVersionInfo): Boolean = on.isAtLeast(minimumServerVersion)
}

// inlined: fetchServerVersion: stands beside APIClientProtocol in :data, in APIClient+ServerVersion.kt there
