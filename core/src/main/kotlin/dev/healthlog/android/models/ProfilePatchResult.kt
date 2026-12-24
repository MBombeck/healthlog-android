package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One field the server did not take, and by which rule. */
@Serializable(with = ProfileRejectedField.Serializer::class)
data class ProfileRejectedField(val path: String, val code: String, val message: String? = null) {
    internal object Serializer : HandWrittenCodable<ProfileRejectedField>("ProfileRejectedField") {
        override fun init(c: KeyedDecodingContainer) =
            ProfileRejectedField(c.decode<String>("path"), c.decodeIfPresent<String>("code").orEmpty(), c.decodeIfPresent<String>("message"))
    }
}

/** The answer to a change of the profile: what is stored now, and what of it was refused. */
@Serializable(with = ProfilePatchResult.Serializer::class)
data class ProfilePatchResult(
    val profile: UserProfile,
    val rejectedFields: List<ProfileRejectedField> = emptyList(),
    val hasInsuranceNumber: Boolean? = null,
    val carriesInsuranceCountry: Boolean = false,
) {
    val isPartial: Boolean
        get() = rejectedFields.isNotEmpty()

    /** The answer leaves the insurance number out on purpose. What is known of it stays, or follows from what was sent. */
    fun merged(onto: UserProfile?, patch: ProfilePatch): UserProfile {
        val sent = patch.insuranceNumber
        val insuranceNumber = when {
            profile.insuranceNumber != null -> profile.insuranceNumber
            hasInsuranceNumber == false -> null
            sent != RecordPatchField.Unchanged && rejectedFields.none { it.path == "insuranceNumber" } -> sent.value?.let(::storedInsuranceNumber)
            else -> onto?.insuranceNumber
        }
        val country = if (carriesInsuranceCountry) profile.insuranceNumberCountry else onto?.insuranceNumberCountry
        val groupNumber = if (carriesInsuranceCountry) profile.insuranceGroupNumber else onto?.insuranceGroupNumber
        val unchanged = insuranceNumber == onto?.insuranceNumber && country == onto?.insuranceNumberCountry
        return profile.copy(
            avatarUrl = profile.avatarUrl ?: onto?.avatarUrl,
            insuranceNumber = insuranceNumber,
            insuranceNumberCountry = country,
            insuranceGroupNumber = groupNumber,
            insuranceNumberDisplay = if (unchanged) onto?.insuranceNumberDisplay else null,
        )
    }

    internal object Serializer : HandWrittenCodable<ProfilePatchResult>("ProfilePatchResult") {
        override fun init(c: KeyedDecodingContainer) = ProfilePatchResult(
            profile = c.json.decodeFromJsonElement(UserProfile.serializer(), JsonObject(c.values)),
            rejectedFields = c.decodeLossyArray<ProfileRejectedField>("rejectedFields"),
            hasInsuranceNumber = tryOrNull { c.decodeIfPresent<Boolean>("hasInsuranceNumber") },
            carriesInsuranceCountry = c.contains("insuranceNumberCountry"),
        )
    }

    companion object {
        /** As the server writes it: without spaces, in capitals. */
        fun storedInsuranceNumber(raw: String): String? = raw.filterNot { it.isWhitespace() }.uppercase().ifEmpty { null }
    }
}

/** A 422 that names the fields: the form puts each reason under its field. */
class ProfileWriteRefusal(val fields: List<ProfileRejectedField>) : Exception() {
    @Serializable(with = BodySerializer::class)
    private class Body(val issues: List<ProfileRejectedField>)

    private object BodySerializer : HandWrittenCodable<Body>("ProfileWriteRefusal.Body") {
        override fun init(c: KeyedDecodingContainer) = Body(
            if (!c.contains("details") || c.decodeNil("details")) emptyList() else c.nestedContainer("details").decodeLossyArray<ProfileRejectedField>("issues"),
        )
    }

    companion object {
        const val routePath = "/api/user/profile"

        fun from(path: String, status: Int, body: ByteArray): ProfileWriteRefusal? {
            if (status != 422 || path != routePath) return null
            val issues = tryOrNull { dev.healthlog.android.util.decodeJSON<Body>(body) }?.issues.orEmpty()
            return if (issues.isEmpty()) null else ProfileWriteRefusal(issues)
        }
    }
}
