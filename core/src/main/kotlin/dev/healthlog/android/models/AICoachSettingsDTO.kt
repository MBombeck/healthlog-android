package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** `/api/auth/me/documents-auto-ai-read`: whether a new document is read by the AI without being asked. Turning it on is the consent for it. Off when missing. */
@Serializable(with = DocumentsAutoAiReadDTO.Serializer::class)
data class DocumentsAutoAiReadDTO(val documentsAutoAiRead: Boolean) {
    internal object Serializer : HandWrittenCodable<DocumentsAutoAiReadDTO>("DocumentsAutoAiReadDTO") {
        override fun init(c: KeyedDecodingContainer) = DocumentsAutoAiReadDTO(c.decodeIfPresent<Boolean>("documentsAutoAiRead") ?: false)
    }
}

@Serializable
data class DocumentsAutoAiReadWrite(val documentsAutoAiRead: Boolean)

/** `/api/auth/me/disable-coach`. The coach is there when it is missing. */
@Serializable(with = DisableCoachDTO.Serializer::class)
data class DisableCoachDTO(val disableCoach: Boolean) {
    internal object Serializer : HandWrittenCodable<DisableCoachDTO>("DisableCoachDTO") {
        override fun init(c: KeyedDecodingContainer) = DisableCoachDTO(c.decodeIfPresent<Boolean>("disableCoach") ?: false)
    }
}

@Serializable
data class DisableCoachWrite(val disableCoach: Boolean)

/** How much the AI of the insights is handed. The two words the server takes. */
enum class InsightsPrivacyMode(override val rawValue: String) : RawRepresentable {
    /** Summaries only. */
    aggregated("aggregated"),

    /** The single readings as well. */
    raw("raw"),
    ;

    val id: String
        get() = rawValue

    /** The key of its name in the catalogue. */
    val labelKey: String
        get() = when (this) {
            aggregated -> "settings.coach.insightsPrivacy.aggregated"
            raw -> "settings.coach.insightsPrivacy.raw"
        }
}

/** `GET /api/insights/settings`, read for this one field. A missing or a new word reads as the careful one. */
@Serializable(with = InsightsPrivacySettingsDTO.Serializer::class)
data class InsightsPrivacySettingsDTO(val privacyMode: InsightsPrivacyMode) {
    internal object Serializer : HandWrittenCodable<InsightsPrivacySettingsDTO>("InsightsPrivacySettingsDTO") {
        override fun init(c: KeyedDecodingContainer) = InsightsPrivacySettingsDTO(
            InsightsPrivacyMode.entries.fromRawValue(c.decodeIfPresent<String>("privacyMode")) ?: InsightsPrivacyMode.aggregated,
        )
    }
}

/** The body of the PUT. */
@Serializable
data class InsightsPrivacyModeWrite(val privacyMode: String) {
    constructor(privacyMode: InsightsPrivacyMode) : this(privacyMode.rawValue)
}
