package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Which text the answers were given in. */
enum class AssessmentWording(override val rawValue: String) : RawRepresentable {
    /** The published text of the language. */
    validated("validated"),

    /** HealthLog's own translation. */
    unvalidatedTranslation("unvalidated_translation"),

    /** The English original, chosen by somebody who reads another language. */
    originalEn("original_en"),
}

/** One check-in of the history: the score, never the answers. */
@Serializable(with = MentalHealthAssessmentDTO.Serializer::class)
data class MentalHealthAssessmentDTO(
    val id: String,
    val instrument: MentalHealthInstrument,
    val locale: String,
    val version: String,
    val totalScore: Int,
    val severityBand: String,
    /** The answer to the ninth question of the PHQ-9 asked for support. */
    val item9Flagged: Boolean,
    val crisisShownAt: String? = null,
    val takenAt: String,
    val createdAt: String,
    val wording: AssessmentWording? = null,
    /** `WEB`, `IOS` or `APPLE_HEALTH`. */
    val source: String? = null,
    /** The score came without its answers. */
    val itemsUnavailable: Boolean = false,
) {
    val isAppleHealthScoreOnly: Boolean
        get() = source == "APPLE_HEALTH" && itemsUnavailable

    internal object Serializer : HandWrittenCodable<MentalHealthAssessmentDTO>("MentalHealthAssessmentDTO") {
        override fun init(c: KeyedDecodingContainer) = MentalHealthAssessmentDTO(
            id = c.decodeIfPresent<String>("id").orEmpty(),
            // An unknown one throws, and the row is left out.
            instrument = c.decodeIfPresent<MentalHealthInstrument>("instrument") ?: MentalHealthInstrument.phq9,
            locale = c.decodeIfPresent<String>("locale") ?: "en",
            version = c.decodeIfPresent<String>("version") ?: "standard",
            totalScore = c.decodeIfPresent<Int>("totalScore") ?: 0,
            severityBand = c.decodeIfPresent<String>("severityBand") ?: "minimal",
            item9Flagged = c.decodeIfPresent<Boolean>("item9Flagged") ?: false,
            crisisShownAt = c.decodeIfPresent<String>("crisisShownAt"),
            takenAt = c.decodeIfPresent<String>("takenAt").orEmpty(),
            createdAt = c.decodeIfPresent<String>("createdAt").orEmpty(),
            wording = AssessmentWording.entries.fromRawValue(tryOrNull { c.decodeIfPresent<String>("wording") }),
            source = tryOrNull { c.decodeIfPresent<String>("source") },
            itemsUnavailable = tryOrNull { c.decodeIfPresent<Boolean>("itemsUnavailable") } ?: false,
        )

        override fun encode(value: MentalHealthAssessmentDTO, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.instrument, "instrument")
            c.encode(value.locale, "locale")
            c.encode(value.version, "version")
            c.encode(value.totalScore, "totalScore")
            c.encode(value.severityBand, "severityBand")
            c.encode(value.item9Flagged, "item9Flagged")
            c.encodeIfPresent(value.crisisShownAt, "crisisShownAt")
            c.encode(value.takenAt, "takenAt")
            c.encode(value.createdAt, "createdAt")
            c.encodeIfPresent(value.wording?.rawValue, "wording")
            c.encodeIfPresent(value.source, "source")
            c.encode(value.itemsUnavailable, "itemsUnavailable")
        }
    }
}

// MARK: - Crisis resources

/** One place that helps, with its numbers and addresses. */
@Serializable(with = CrisisResource.Serializer::class)
data class CrisisResource(val id: String, val contacts: List<String>) {
    internal object Serializer : HandWrittenCodable<CrisisResource>("CrisisResource") {
        override fun init(c: KeyedDecodingContainer) =
            CrisisResource(id = c.decodeIfPresent<String>("id").orEmpty(), contacts = c.decodeIfPresent<List<String>>("contacts").orEmpty())

        override fun encode(value: CrisisResource, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.contacts, "contacts")
        }
    }
}

/** Where to turn to in one country. */
@Serializable(with = CrisisResourceSet.Serializer::class)
data class CrisisResourceSet(val emergencyNumber: String, val resources: List<CrisisResource>) {
    internal object Serializer : HandWrittenCodable<CrisisResourceSet>("CrisisResourceSet") {
        override fun init(c: KeyedDecodingContainer) = CrisisResourceSet(
            emergencyNumber = c.decodeIfPresent<String>("emergencyNumber").orEmpty(),
            resources = c.decodeIfPresent<List<CrisisResource>>("resources").orEmpty(),
        )

        override fun encode(value: CrisisResourceSet, c: KeyedEncodingContainer) {
            c.encode(value.emergencyNumber, "emergencyNumber")
            c.encode(value.resources, "resources")
        }
    }
}

// MARK: - Request / response

@Serializable
data class CreateAssessmentRequest(
    val instrument: MentalHealthInstrument,
    val items: List<Int>,
    /** The question no score counts. */
    val functionalDifficulty: Int? = null,
    /** The language the questions were shown in, with the region of the device. */
    val locale: String? = null,
    val englishOriginal: Boolean? = null,
    val source: String? = null,
    /** Also the `Idempotency-Key`: the same check-in is never stored twice. */
    val externalId: String? = null,
)

@Serializable(with = CreateAssessmentResponse.Serializer::class)
data class CreateAssessmentResponse(
    val assessment: MentalHealthAssessmentDTO,
    val actionThreshold: Int,
    /** Only with an answer that asked for support. */
    val crisis: CrisisResourceSet?,
) {
    internal object Serializer : HandWrittenCodable<CreateAssessmentResponse>("CreateAssessmentResponse") {
        override fun init(c: KeyedDecodingContainer) = CreateAssessmentResponse(
            assessment = c.decode<MentalHealthAssessmentDTO>("assessment"),
            actionThreshold = c.decodeIfPresent<Int>("actionThreshold") ?: 10,
            crisis = c.decodeIfPresent<CrisisResourceSet>("crisis"),
        )
    }
}

/** A row or a trend that cannot be read goes alone. */
@Serializable(with = MentalHealthHistoryResponse.Serializer::class)
data class MentalHealthHistoryResponse(val assessments: List<MentalHealthAssessmentDTO>, val trends: List<MentalHealthTrendDTO> = emptyList()) {
    internal object Serializer : HandWrittenCodable<MentalHealthHistoryResponse>("MentalHealthHistoryResponse") {
        override fun init(c: KeyedDecodingContainer) = MentalHealthHistoryResponse(
            assessments = c.decodeLossyArray<MentalHealthAssessmentDTO>("assessments"),
            trends = tryOrNull { c.decodeLossyArray<MentalHealthTrendDTO>("trends") }.orEmpty(),
        )
    }
}
// omitted: LossyAssessmentRow: decodeLossyArray does it
