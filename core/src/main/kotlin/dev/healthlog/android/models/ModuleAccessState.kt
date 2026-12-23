package dev.healthlog.android.models

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable

/**
 * Why a module is on or off, from `moduleAccess` of `GET /api/auth/me`. The
 * flag in `modules` decides, this explains it. A word this app does not know
 * still means off, for a reason it cannot name.
 */
@Serializable(with = ModuleAccessState.Serializer::class)
enum class ModuleAccessState(override val rawValue: String) : RawRepresentable {
    enabled("enabled"),

    /** The person's own choice. */
    disabled("disabled"),

    /** A grant to this record does not reach it. */
    notGranted("not_granted"),

    /** The operator switched it off. */
    unavailable("unavailable"),
    unknown("__UNKNOWN__"),
    ;

    val impliesEnabled: Boolean
        get() = this == enabled

    /** Only the person's own choice can be undone here. */
    val offersSwitch: Boolean
        get() = this == enabled || this == disabled

    val offReason: String?
        get() = when (this) {
            enabled -> null
            disabled -> localized("module.access.off.disabled")
            notGranted -> localized("module.access.off.notGranted")
            unavailable -> localized("module.access.off.unavailable")
            unknown -> localized("module.access.off.unknown")
        }

    object Serializer : TolerantServerEnum<ModuleAccessState>(entries, unknownFallback = unknown, wireVocabulary = "module access state")

    companion object {
        val serverCases: List<ModuleAccessState> = entries.filter { it != unknown }
    }
}

/** Flag and reason contradict each other. Said once for each module. */
object ModuleAccessDisagreementLog {
    private val seen: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun note(wireKey: String, enabled: Boolean, state: ModuleAccessState) {
        if (!seen.add(wireKey)) return
        HLLog.api.warning("Module $wireKey: modules=$enabled disagrees with moduleAccess=${state.rawValue}, the flag wins, no reason shown")
    }
}

// omitted: offReasonKey: the key stands in `offReason`
// omitted: UnknownModuleAccessStateLog, noteFirstSighting: TolerantServerEnum notes an unknown word
