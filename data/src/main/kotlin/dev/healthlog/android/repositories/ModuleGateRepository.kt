package dev.healthlog.android.repositories

import dev.healthlog.android.models.AIAccountBlock
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** What `GET /api/auth/me` says about the modules and the server. */
@Serializable(with = AuthMeModules.Serializer::class)
data class AuthMeModules(
    /** Null on a server without modules: then everything is on. */
    val modules: Map<String, Boolean>?,
    val moduleAccess: Map<String, ModuleAccessState>? = null,
    /** From the route of the modules alone. */
    val updatedAt: String? = null,
    val features: ServerFeatures? = null,
    /** The account's span for "remind me later". */
    val medicationSnoozeMinutes: Int? = null,
    /** The server has an [ai] block: it knows what the account may do with AI and resolves the consent. */
    val reportsAICapabilities: Boolean = false,
    val ai: AIAccountBlock? = null,
) {
    internal object Serializer : HandWrittenCodable<AuthMeModules>("AuthMeModules") {
        override fun init(c: KeyedDecodingContainer) = AuthMeModules(
            modules = c.decodeIfPresent<Map<String, Boolean>>("modules"),
            moduleAccess = c.decodeIfPresent<Map<String, ModuleAccessState>>("moduleAccess"),
            updatedAt = c.decodeIfPresent<String>("updatedAt"),
            features = tryOrNull { c.decodeIfPresent<ServerFeatures>("features") },
            medicationSnoozeMinutes = tryOrNull { c.decodeIfPresent<SnoozePrefs>("notificationPrefs") }?.medication?.minutes,
            reportsAICapabilities = tryOrNull { c.decodeIfPresent<JsonObject>("ai") } != null,
            ai = tryOrNull { c.decodeIfPresent<AIAccountBlock>("ai") },
        )
    }

    @Serializable(with = SnoozePrefsSerializer::class)
    internal class SnoozePrefs(val medication: Medication?) {
        @Serializable(with = SnoozeMedicationSerializer::class)
        internal class Medication(val minutes: Int?)
    }

    internal object SnoozePrefsSerializer : HandWrittenCodable<SnoozePrefs>("AuthMeModules.SnoozePrefs") {
        override fun init(c: KeyedDecodingContainer) = SnoozePrefs(tryOrNull { c.decodeIfPresent<SnoozePrefs.Medication>("medication") })
    }

    internal object SnoozeMedicationSerializer : HandWrittenCodable<SnoozePrefs.Medication>("AuthMeModules.SnoozePrefs.Medication") {
        override fun init(c: KeyedDecodingContainer) = SnoozePrefs.Medication(tryOrNull { c.decodeIfPresent<Int>("snoozeMinutes") })
    }
}

class ModuleGateRepository(private val api: APIClientProtocol) {
    suspend fun fetchModules(): Map<String, Boolean>? = fetchModuleGateState().modules

    suspend fun fetchModuleGateState(): AuthMeModules = api.send(APIRequest.get<AuthMeModules>("/api/auth/me"))

    private var baseUpdatedAt: String? = null

    fun currentModulesToken(): String? = baseUpdatedAt

    /** Only the modules named in [changes] are written. Answers what is on afterwards. */
    suspend fun updateModules(changes: Map<String, Boolean>): Map<String, Boolean> = withOptimisticConflictRetry(
        OptimisticConflictCode.modules, baseUpdatedAt,
        write = { token ->
            val echoed = api.send(APIRequest.patch<AuthMeModules, _>("/api/auth/me/modules", OptimisticWriteBody(changes, token)))
            baseUpdatedAt = echoed.updatedAt
            echoed.modules.orEmpty()
        },
        reread = { fetchModulesToken() },
    )

    private suspend fun fetchModulesToken(): String? =
        api.send(APIRequest.get<AuthMeModules>("/api/auth/me/modules")).updatedAt.also { baseUpdatedAt = it }
}

// omitted: ai: what the AI block of the account says, with the coach package; that there is one is `reportsAICapabilities`
// inlined: ModulesPatchDTO, WireKey, intValue, stringValue: a map is its own body here
// omitted: prefs: `notificationPrefs`, read in one line
