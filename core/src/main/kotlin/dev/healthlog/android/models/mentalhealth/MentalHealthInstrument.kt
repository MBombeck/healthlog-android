package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The four questionnaires with their scales. Their words come from the server, see [QuestionnaireWordingCatalog]. */
@Serializable(with = MentalHealthInstrumentSerializer::class)
enum class MentalHealthInstrument(override val rawValue: String) : RawRepresentable {
    phq9("PHQ9"),
    gad7("GAD7"),
    who5("WHO5"),
    sci("SCI"),
    ;

    val id: String
        get() = rawValue
    val keySegment: String
        get() = when (this) {
            phq9 -> "phq9"
            gad7 -> "gad7"
            who5 -> "who5"
            sci -> "sci"
        }
    val itemCount: Int
        get() = when (this) {
            phq9 -> 9
            gad7 -> 7
            who5 -> 5
            sci -> 8
        }
    val maxScore: Int
        get() = when (this) {
            phq9 -> 27
            gad7 -> 21
            who5 -> 100
            sci -> 32
        }
    val itemMax: Int
        get() = when (this) {
            phq9, gad7 -> 3
            sci -> 4
            who5 -> 5
        }
    val optionOrder: List<Int>
        get() = when (this) {
            phq9, gad7 -> listOf(0, 1, 2, 3)
            who5 -> listOf(5, 4, 3, 2, 1, 0)
            sci -> listOf(4, 3, 2, 1, 0)
        }

    /** The SCI has four different scales. */
    val optionGroups: List<String>?
        get() = when (this) {
            sci -> listOf("duration", "duration", "nights", "quality", "impact", "impact", "impact", "problemDuration")
            phq9, gad7, who5 -> null
        }

    fun anchorGroup(forItem: Int): String = optionGroups?.getOrNull(forItem) ?: singleAnchorGroup

    /** The text that stands in front of each question. */
    val stemIDs: List<String>
        get() = when (this) {
            phq9, gad7, who5 -> List(itemCount) { "period" }
            sci -> listOf("night", "night", "night", "night", "impact", "impact", "impact", "finally")
        }

    fun wording(`in`: AppLanguage): QuestionnaireWording? = QuestionnaireWordingCatalog.wording(this, language = `in`)

    val scoreMultiplier: Int
        get() = when (this) {
            who5 -> 4
            phq9, gad7, sci -> 1
        }
    val higherIsBetter: Boolean
        get() = when (this) {
            phq9, gad7 -> false
            who5, sci -> true
        }

    /** One more question of the PHQ-9 that no score counts. */
    val showsFunctionalFollowUp: Boolean
        get() = this == phq9
    val actionThreshold: Int
        get() = when (this) {
            phq9, gad7 -> 10
            who5 -> 50
            sci -> 16
        }
    val safetyItemIndex: Int?
        get() = if (this == phq9) 8 else null
    val bands: List<Band>
        get() = when (this) {
            phq9 -> listOf(
                Band(key = "minimal", min = 0, max = 4),
                Band(key = "mild", min = 5, max = 9),
                Band(key = "moderate", min = 10, max = 14),
                Band(key = "modSevere", min = 15, max = 19),
                Band(key = "severe", min = 20, max = 27),
            )
            gad7 -> listOf(
                Band(key = "minimal", min = 0, max = 4),
                Band(key = "mild", min = 5, max = 9),
                Band(key = "moderate", min = 10, max = 14),
                Band(key = "severe", min = 15, max = 21),
            )
            who5 -> listOf(Band(key = "low", min = 0, max = 50), Band(key = "good", min = 51, max = 100))
            sci -> listOf(Band(key = "belowThreshold", min = 0, max = 16), Band(key = "aboveThreshold", min = 17, max = 32))
        }

    /** The languages whose text is a published translation, as far as it was fetched. */
    val validatedItemLocales: Set<String>
        get() = AppLanguage.entries.filter { wording(`in` = it)?.validated == true }.mapTo(mutableSetOf()) { it.rawValue }

    fun hasValidatedItems(locale: String): Boolean = (locale.lowercase().split('-', '_').firstOrNull { it.isNotEmpty() } ?: locale.lowercase()) in validatedItemLocales

    /** Whose words these are, as the server has it. Without its word the line this app knows; the licences demand one. */
    val attribution: String
        get() = AppLanguage.entries.firstNotNullOfOrNull { language -> wording(`in` = language)?.attribution?.takeIf { it.isNotBlank() } } ?: ownAttribution

    internal val ownAttribution: String
        get() = when (this) {
            phq9, gad7 -> MentalHealthAttribution.text
            who5 -> MentalHealthAttribution.who5
            sci -> MentalHealthAttribution.sci
        }

    data class Band(val key: String, val min: Int, val max: Int)

    fun scoreTotal(items: List<Int>): Int = items.sum() * scoreMultiplier

    fun severityBand(forTotal: Int): String = (bands.firstOrNull { forTotal in it.min..it.max } ?: bands.last()).key

    /** On the side of the threshold that gives reason to talk to somebody. */
    fun needsFollowUp(forTotal: Int, threshold: Int = actionThreshold): Boolean = if (higherIsBetter) forTotal <= threshold else forTotal >= threshold

    /** Any answer to the ninth question but "not at all". */
    fun isSafetyFlagged(items: List<Int>): Boolean = safetyItemIndex?.let(items::getOrNull)?.let { it > 0 } ?: false

    companion object {
        /** The scale of a questionnaire that has only one. */
        internal const val singleAnchorGroup = "all"
    }
}

/** Throws at a questionnaire this build does not know: its row is left out, and never read as a PHQ-9. */
internal object MentalHealthInstrumentSerializer : KSerializer<MentalHealthInstrument> {
    override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.MentalHealthInstrument", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): MentalHealthInstrument {
        val raw = decoder.decodeString()
        return MentalHealthInstrument.entries.fromRawValue(raw) ?: throw SerializationException("Unknown mental-health instrument \"$raw\"")
    }

    override fun serialize(encoder: Encoder, value: MentalHealthInstrument) = encoder.encodeString(value.rawValue)
}

/** Demanded by the licences word for word, so in no other language. */
object MentalHealthAttribution {
    const val text = "Developed by Drs. Robert L. Spitzer, Janet B.W. Williams, Kurt Kroenke and " +
        "colleagues, with an educational grant from Pfizer Inc. No permission " +
        "required to reproduce, translate, display or distribute."
    const val who5 = "World Health Organization. The World Health Organization-Five Well-Being " +
        "Index (WHO-5). Geneva: World Health Organization; 2024. Licence: " +
        "CC BY-NC-SA 3.0 IGO. WHO does not endorse this application."
    const val sci = "Espie CA, Kyle SD, Hames P, et al. The Sleep Condition Indicator: a " +
        "clinical screening tool to evaluate insomnia disorder. BMJ Open " +
        "2014;4:e004183. © Sleepio Limited; free for non-commercial use (CC BY-NC)."
}
