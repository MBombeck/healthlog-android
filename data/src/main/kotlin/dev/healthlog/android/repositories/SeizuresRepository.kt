package dev.healthlog.android.repositories

import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.lenientList
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDiaryDTO
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureRescueDosePatch
import dev.healthlog.android.models.seizures.SeizureSettingsDTO
import dev.healthlog.android.models.seizures.SeizureSettingsPatch
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.percentEncode
import dev.healthlog.android.util.tryOrNull
import dev.healthlog.android.util.urlPathAllowed
import java.time.Instant
import kotlinx.serialization.Serializable

/** The diary of seizures. Written online only: the summary and the clusters come from the server with every read. */
class SeizuresRepository(private val api: APIClientProtocol) {
    /** The last 90 days, or [from] to [to]. */
    suspend fun diary(from: Instant? = null, to: Instant? = null): SeizureDiaryDTO = api.send(
        APIRequest.get<SeizureDiaryDTO>(
            path,
            query = listOfNotNull(from?.let { "from" to SeizureDateFormat.wire(it) }, to?.let { "to" to SeizureDateFormat.wire(it) }),
        ),
    )

    /** A single seizure, however old. Null when the server does not know it. */
    suspend fun event(id: String): SeizureEventDTO? = try {
        api.send(APIRequest.get<SeizureEventRead>("/api/seizures/events/${escaped(id)}")).event
    } catch (error: HLError.Server) {
        if (error.status == 404) null else throw error
    }

    /** The seizure, bare or below `event`. */
    @Serializable(with = SeizureEventRead.Serializer::class)
    internal data class SeizureEventRead(val event: SeizureEventDTO) {
        internal object Serializer : HandWrittenCodable<SeizureEventRead>("SeizureEventRead") {
            override fun init(c: KeyedDecodingContainer) = SeizureEventRead(
                tryOrNull { c.decode<SeizureEventDTO>("event") } ?: c.json.decodeFromJsonElement(SeizureEventDTO.serializer(), c.values),
            )
        }
    }

    suspend fun createEvent(body: SeizureEventWrite, idempotencyKey: IdempotencyKey): SeizureEventDTO =
        api.send(APIRequest.post<SeizureEventDTO, _>(eventsPath, body, idempotencyKey = idempotencyKey))

    suspend fun updateEvent(id: String, body: SeizureEventWrite): SeizureEventDTO =
        api.send(APIRequest.patch<SeizureEventDTO, _>("/api/seizures/events/${escaped(id)}", body))

    /** For good. The server also takes back the intakes its rescue doses wrote. */
    suspend fun deleteEvent(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/seizures/events/${escaped(id)}"))

    suspend fun addRescueDose(eventId: String, body: SeizureRescueDoseCreate, idempotencyKey: IdempotencyKey): SeizureRescueDoseDTO =
        api.send(APIRequest.post<SeizureRescueDoseDTO, _>("/api/seizures/events/${escaped(eventId)}/rescue", body, idempotencyKey = idempotencyKey))

    suspend fun updateRescueDose(eventId: String, doseId: String, body: SeizureRescueDosePatch): SeizureRescueDoseDTO =
        api.send(APIRequest.patch<SeizureRescueDoseDTO, _>("/api/seizures/events/${escaped(eventId)}/rescue/${escaped(doseId)}", body))

    suspend fun deleteRescueDose(eventId: String, doseId: String) =
        api.sendVoid(APIRequest.delete<EmptyPayload>("/api/seizures/events/${escaped(eventId)}/rescue/${escaped(doseId)}"))

    @Serializable(with = TypeList.Serializer::class)
    internal data class TypeList(val types: List<SeizureTypeDTO>) {
        internal object Serializer : HandWrittenCodable<TypeList>("SeizuresRepository.TypeList") {
            override fun init(c: KeyedDecodingContainer) = TypeList(c.lenientList<SeizureTypeDTO>("types"))
        }
    }

    /** Every type, also the archived ones. */
    suspend fun types(): List<SeizureTypeDTO> = api.send(APIRequest.get<TypeList>(typesPath)).types

    suspend fun createType(body: SeizureTypeWrite): SeizureTypeDTO = api.send(APIRequest.post<SeizureTypeDTO, _>(typesPath, body))

    suspend fun updateType(id: String, body: SeizureTypeWrite): SeizureTypeDTO = api.send(APIRequest.patch<SeizureTypeDTO, _>("/api/seizures/types/${escaped(id)}", body))

    /** Refused while seizures name the type. It can be archived then. */
    suspend fun deleteType(id: String) = api.sendVoid(APIRequest.delete<EmptyPayload>("/api/seizures/types/${escaped(id)}"))

    suspend fun settings(): SeizureSettingsDTO = api.send(APIRequest.get<SeizureSettingsDTO>(settingsPath))

    suspend fun updateSettings(rule: SeizureClusterRule): SeizureSettingsDTO =
        api.send(APIRequest.patch<SeizureSettingsDTO, _>(settingsPath, SeizureSettingsPatch(rule = rule)))

    companion object {
        private const val path = "/api/seizures"
        private const val eventsPath = "/api/seizures/events"
        private const val typesPath = "/api/seizures/types"
        private const val settingsPath = "/api/seizures/settings"

        /** The server reads three years at once and no more. */
        const val maxDiarySpanDays = 3 * 365

        /** The module is off for this record or for the whole server. */
        fun isSeizuresDisabled(error: Throwable): Boolean = when (error) {
            is HLError.ModuleDisabled -> error.module == SeizuresModule.wireKey
            is HLError.Server -> error.status == 403 && error.code == "seizures.disabled"
            else -> false
        }

        fun isTypeInUse(error: Throwable): Boolean = error is HLError.Server && error.status == 409 && error.code == "seizures.type.inUse"

        /** A record holds twelve active types. */
        fun isTypeLimit(error: Throwable): Boolean = error is HLError.Server && error.status == 422 && error.code == "seizures.type.limit"

        private fun escaped(id: String): String = percentEncode(id, allowed = urlPathAllowed.replace("/", ""))
    }
}

/** Off until the record asks for it, so a module map without the word means off. */
object SeizuresModule {
    val wireKey: String = ModuleKey.seizures.wireKey

    fun isAvailable(modules: Map<String, Boolean>?): Boolean = modules?.get(wireKey) == true
}
// inlined: SeizureRoutePaths, isWriteLevelPost: APIClient, which holds the paths a grant to write reaches
