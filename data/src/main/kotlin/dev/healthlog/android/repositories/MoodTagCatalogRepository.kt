package dev.healthlog.android.repositories

import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCategoryDTO
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.EmptyResponse
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The tags of the picker, kept for a day, and everything the management page changes about them. An actor in Swift. */
class MoodTagCatalogRepository(
    private val api: APIClientProtocol,
    /** Seconds. */
    private val cacheTTL: Double = 86_400.0,
    private val clock: () -> Instant = { HLClock.now() },
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val isolation = dispatcher.limitedParallelism(1)
    private var cached: MoodTagCatalog? = null
    private var cachedAt: Instant? = null

    /** `updatedAt` of the order last read or written. */
    @Volatile
    private var layoutToken: String? = null

    fun currentLayoutToken(): String? = layoutToken

    /** Never fails: without an answer the last one stands, or the tags the app brings along. */
    suspend fun catalog(): MoodTagCatalog = withContext(isolation) {
        val held = cached
        val at = cachedAt
        if (held != null && at != null && clock().timeIntervalSince(at) < cacheTTL) return@withContext held
        try {
            val payload = fetchFromServer()
            if (payload.isEmpty) return@withContext cached ?: bundledFallback
            cached = payload
            cachedAt = clock()
            payload
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.api.warning("MoodTagCatalogRepository fetch failed; falling back")
            cached ?: bundledFallback
        }
    }

    suspend fun invalidateCache() = withContext(isolation) {
        cached = null
        cachedAt = null
    }

    /** Whether an answer of the server is held. */
    suspend fun cacheState(): Boolean = withContext(isolation) { cached != null }

    private suspend fun fetchFromServer(): MoodTagCatalog = api.send(APIRequest.get<MoodTagCatalog>("/api/mood/tags"))

    // MARK: - Management read and mutations

    /** With the hidden and the archived ones, and how often each is used. */
    suspend fun managementCatalog(): MoodTagCatalog =
        api.send(APIRequest.get<MoodTagCatalog>("/api/mood/tags", query = listOf("include" to "hidden,archived,usage")))

    suspend fun createCustom(label: String, icon: String?, categoryKey: String?): MoodTagDTO =
        api.send(APIRequest.post<MoodTagDTO, _>("/api/mood/tags/custom", CreateCustomTagRequest(label, icon, categoryKey))).also { invalidateCache() }

    suspend fun updateCustom(key: String, label: String?, icon: String?, isActive: Boolean?, categoryKey: String? = null): MoodTagDTO {
        val body = UpdateCustomTagRequest(label, icon, isActive, categoryKey)
        return api.send(APIRequest.patch<MoodTagDTO, _>("/api/mood/tags/custom/${pathComponent(key)}", body)).also { invalidateCache() }
    }

    /** [purge] takes it off every entry for good. */
    suspend fun deleteCustom(key: String, purge: Boolean = false) {
        api.send(APIRequest<EmptyResponse>(HTTPMethod.delete, "/api/mood/tags/custom/${pathComponent(key)}", query = purgeQuery(purge)))
        invalidateCache()
    }

    suspend fun setCatalogueHidden(key: String, hidden: Boolean) {
        api.send(APIRequest.put<EmptyResponse, _>("/api/mood/tags/${pathComponent(key)}/hidden", SetHiddenRequest(hidden)))
        invalidateCache()
    }

    suspend fun createGroup(label: String, icon: String?): MoodTagCategoryDTO =
        api.send(APIRequest.post<MoodTagCategoryDTO, _>("/api/mood/tags/groups", CreateMoodTagGroupRequest(label, icon))).also { invalidateCache() }

    suspend fun updateGroup(key: String, label: String?, icon: String?, isActive: Boolean?): MoodTagCategoryDTO {
        val body = UpdateMoodTagGroupRequest(label, icon, isActive)
        return api.send(APIRequest.patch<MoodTagCategoryDTO, _>("/api/mood/tags/groups/${pathComponent(key)}", body)).also { invalidateCache() }
    }

    suspend fun deleteGroup(key: String, purge: Boolean = false): DeleteMoodTagGroupResponse {
        val request = APIRequest<DeleteMoodTagGroupResponse>(HTTPMethod.delete, "/api/mood/tags/groups/${pathComponent(key)}", query = purgeQuery(purge))
        return api.send(request).also { invalidateCache() }
    }

    suspend fun layout(): MoodTagLayoutDTO = api.send(APIRequest.get<MoodTagLayoutDTO>("/api/mood/tags/layout")).also { layoutToken = it.updatedAt }

    /** The other half of the order stays as the server has it. After a conflict it is taken from the fresh answer. */
    suspend fun updateGroupOrder(groupOrder: List<String>): MoodTagLayoutDTO {
        val current = layout()
        return putLayout(MoodTagLayoutDTO(groupOrder, current.placements)) { fresh -> MoodTagLayoutDTO(groupOrder, fresh.placements) }
    }

    suspend fun updatePlacements(placements: Map<String, List<String>>): MoodTagLayoutDTO {
        val current = layout()
        return putLayout(MoodTagLayoutDTO(current.groupOrder, placements)) { fresh -> MoodTagLayoutDTO(fresh.groupOrder, placements) }
    }

    /** Names the state it was made from; when another device was faster, the change is made again on top of its. */
    suspend fun putLayout(layout: MoodTagLayoutDTO, reapply: (MoodTagLayoutDTO) -> MoodTagLayoutDTO = { it }): MoodTagLayoutDTO {
        var body = layout
        return withOptimisticConflictRetry(
            conflictCode = OptimisticConflictCode.moodTagLayout,
            token = layoutToken,
            write = { token ->
                val updated = api.send(APIRequest.put<MoodTagLayoutDTO, _>("/api/mood/tags/layout", OptimisticWriteBody(body, baseUpdatedAt = token)))
                layoutToken = updated.updatedAt
                invalidateCache()
                updated
            },
            reread = {
                val fresh = layout()
                body = reapply(fresh)
                fresh.updatedAt
            },
        )
    }

    companion object {
        private fun purgeQuery(purge: Boolean) = if (purge) listOf("purge" to "true") else emptyList()

        /** The keys carry a colon, which stays; everything else that is no letter or digit is written in percents. */
        private fun pathComponent(raw: String): String = buildString {
            for (byte in raw.encodeToByteArray()) {
                val character = byte.toInt().toChar()
                if (byte >= 0 && (character.isLetterOrDigit() || character in "-._~:")) append(character) else append("%%%02X".format(byte.toInt() and 0xFF))
            }
        }

        /** What is there before the first answer and without a network. */
        val bundledFallback = MoodTagCatalog(
            listOf(
                MoodTagCategoryDTO(
                    key = "feelings", labelKey = "mood.tagCategory.feelings", icon = "Heart",
                    tags = listOf(
                        MoodTagDTO(key = "happy", labelKey = "mood.tag.happy", icon = "Smile"),
                        MoodTagDTO(key = "excited", labelKey = "mood.tag.excited", icon = "Zap"),
                        MoodTagDTO(key = "grateful", labelKey = "mood.tag.grateful", icon = "HandHeart"),
                        MoodTagDTO(key = "relaxed", labelKey = "mood.tag.relaxed", icon = "CloudSun"),
                        MoodTagDTO(key = "content", labelKey = "mood.tag.content", icon = "ThumbsUp"),
                        MoodTagDTO(key = "tired", labelKey = "mood.tag.tired", icon = "Moon"),
                        MoodTagDTO(key = "unsure", labelKey = "mood.tag.unsure", icon = "HelpCircle"),
                        MoodTagDTO(key = "bored", labelKey = "mood.tag.bored", icon = "Meh"),
                        MoodTagDTO(key = "tense", labelKey = "mood.tag.tense", icon = "AlertTriangle"),
                        MoodTagDTO(key = "angry", labelKey = "mood.tag.angry", icon = "Flame"),
                        MoodTagDTO(key = "stressed", labelKey = "mood.tag.stressed", icon = "Brain"),
                        MoodTagDTO(key = "sad", labelKey = "mood.tag.sad", icon = "Frown"),
                    ),
                ),
                MoodTagCategoryDTO(
                    key = "sleep", labelKey = "mood.tagCategory.sleep", icon = "BedDouble",
                    tags = listOf(
                        MoodTagDTO(key = "slept_well", labelKey = "mood.tag.sleptWell", icon = "Moon"),
                        MoodTagDTO(key = "slept_ok", labelKey = "mood.tag.sleptOk", icon = "CloudMoon"),
                        MoodTagDTO(key = "slept_poorly", labelKey = "mood.tag.sleptPoorly", icon = "MoonStar"),
                        MoodTagDTO(key = "early_night", labelKey = "mood.tag.earlyNight", icon = "Clock"),
                    ),
                ),
                MoodTagCategoryDTO(
                    key = "health", labelKey = "mood.tagCategory.health", icon = "HeartPulse",
                    tags = listOf(
                        MoodTagDTO(key = "worked_out", labelKey = "mood.tag.workedOut", icon = "Dumbbell"),
                        MoodTagDTO(key = "ate_well", labelKey = "mood.tag.ateWell", icon = "Apple"),
                        MoodTagDTO(key = "hydrated", labelKey = "mood.tag.hydrated", icon = "GlassWater"),
                        MoodTagDTO(key = "walked", labelKey = "mood.tag.walked", icon = "Footprints"),
                        MoodTagDTO(key = "alcohol", labelKey = "mood.tag.alcohol", icon = "Wine"),
                    ),
                ),
                MoodTagCategoryDTO(
                    key = "social", labelKey = "mood.tagCategory.social", icon = "Users",
                    tags = listOf(
                        MoodTagDTO(key = "family", labelKey = "mood.tag.family", icon = "House"),
                        MoodTagDTO(key = "friends", labelKey = "mood.tag.friends", icon = "Users"),
                        MoodTagDTO(key = "party", labelKey = "mood.tag.party", icon = "PartyPopper"),
                        MoodTagDTO(key = "alone", labelKey = "mood.tag.alone", icon = "User"),
                    ),
                ),
                MoodTagCategoryDTO(
                    key = "work", labelKey = "mood.tagCategory.work", icon = "Briefcase",
                    tags = listOf(
                        MoodTagDTO(key = "productive", labelKey = "mood.tag.productive", icon = "CheckCircle"),
                        MoodTagDTO(key = "overtime", labelKey = "mood.tag.overtime", icon = "ClockAlert"),
                        MoodTagDTO(key = "day_off", labelKey = "mood.tag.dayOff", icon = "Plane"),
                        MoodTagDTO(key = "travel", labelKey = "mood.tag.travel", icon = "Plane"),
                        MoodTagDTO(key = "sick_day", labelKey = "mood.tag.sickDay", icon = "Thermometer"),
                    ),
                ),
            ),
        )
    }
}

// MARK: - Management request and response DTOs

@Serializable
data class CreateCustomTagRequest(val label: String, val icon: String?, val categoryKey: String?)

/** Only what is named changes. */
@Serializable
data class UpdateCustomTagRequest(val label: String?, val icon: String?, val isActive: Boolean?, val categoryKey: String? = null)

@Serializable
data class CreateMoodTagGroupRequest(val label: String, val icon: String?)

@Serializable
data class UpdateMoodTagGroupRequest(val label: String?, val icon: String?, val isActive: Boolean?)

@Serializable
data class DeleteMoodTagGroupResponse(val key: String, val purged: Boolean, val rehomedCount: Int)

/** Which group comes first, and which tag stands where. */
@Serializable(with = MoodTagLayoutDTO.Serializer::class)
data class MoodTagLayoutDTO(
    val groupOrder: List<String>,
    val placements: Map<String, List<String>>,
    /** Sent back as `baseUpdatedAt`, never inside the order itself. */
    val updatedAt: String? = null,
) {
    internal object Serializer : HandWrittenCodable<MoodTagLayoutDTO>("MoodTagLayoutDTO") {
        override fun init(c: KeyedDecodingContainer) = MoodTagLayoutDTO(
            groupOrder = c.decodeIfPresent<List<String>>("groupOrder").orEmpty(),
            placements = c.decodeIfPresent<Map<String, List<String>>>("placements").orEmpty(),
            updatedAt = c.decodeIfPresent<String>("updatedAt"),
        )

        override fun encode(value: MoodTagLayoutDTO, c: KeyedEncodingContainer) {
            c.encode(value.groupOrder, "groupOrder")
            c.encode(value.placements, "placements")
        }
    }
}

@Serializable
data class SetHiddenRequest(val hidden: Boolean)
