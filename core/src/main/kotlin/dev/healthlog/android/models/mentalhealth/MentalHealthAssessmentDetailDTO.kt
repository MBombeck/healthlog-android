package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `GET /api/mental-health/assessments/{id}`: one check-in with its answers. */
@Serializable(with = MentalHealthAssessmentDetailDTO.Serializer::class)
data class MentalHealthAssessmentDetailDTO(
    val id: String,
    val instrument: MentalHealthInstrument,
    val totalScore: Int,
    val items: List<Int>?,
    val itemsUnavailable: Boolean,
    val source: String?,
) {
    sealed interface Answers {
        data class Shown(val items: List<Int>) : Answers

        /** A score that was sent without them. */
        data object NotShared : Answers

        data object Unreadable : Answers
    }

    val isFromAppleHealth: Boolean
        get() = source == "APPLE_HEALTH"
    val answers: Answers
        get() = when {
            !itemsUnavailable && !items.isNullOrEmpty() -> Answers.Shown(items)
            isFromAppleHealth -> Answers.NotShared
            else -> Answers.Unreadable
        }

    /** Stands where the answers would. */
    val missingAnswersNote: String?
        get() = when (answers) {
            is Answers.Shown -> null
            Answers.NotShared -> localized("mentalHealth.answers.notShared")
            Answers.Unreadable -> localized("mentalHealth.answers.unreadable")
        }

    internal object Serializer : HandWrittenCodable<MentalHealthAssessmentDetailDTO>("MentalHealthAssessmentDetailDTO") {
        override fun init(c: KeyedDecodingContainer) = MentalHealthAssessmentDetailDTO(
            id = c.decodeIfPresent<String>("id").orEmpty(),
            instrument = c.decodeIfPresent<MentalHealthInstrument>("instrument") ?: MentalHealthInstrument.phq9,
            totalScore = tryOrNull { c.decodeIfPresent<Int>("totalScore") } ?: 0,
            items = tryOrNull { c.decodeIfPresent<List<Int>>("items") },
            itemsUnavailable = tryOrNull { c.decodeIfPresent<Boolean>("itemsUnavailable") } ?: false,
            source = tryOrNull { c.decodeIfPresent<String>("source") },
        )
    }
}
