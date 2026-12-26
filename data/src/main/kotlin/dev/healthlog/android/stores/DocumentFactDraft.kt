package dev.healthlog.android.stores

import dev.healthlog.android.screens.labs.LabResultType
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.documents.DocumentFactDecision
import dev.healthlog.android.models.documents.ExtractedFact
import dev.healthlog.android.models.documents.ExtractedFactType
import dev.healthlog.android.models.documents.HLJSONValue
import dev.healthlog.android.models.documents.numberValue
import dev.healthlog.android.models.documents.stringValue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * One fact a document states, as the review shows it: what was read, what the
 * person made of it, and their decision.
 *
 * Nothing is decided in silence. A rejected fact is gone for good and a fully
 * decided document cannot be read again, so leaving a fact open is a choice of
 * its own and never means "discard". Only a lab value that was read clearly
 * starts on "take over"; a diagnosis and a medication always start open, as does
 * everything the reader was unsure about or could not place in the document, and
 * a value that is kept already.
 */
data class DocumentFactDraft(
    /** As the server holds it. */
    val fact: ExtractedFact,
    /** The fields as the server holds them. */
    val read: Fields,
    /** The reader was unsure, its marker belongs to another sample, or no words of the document stand behind the value. */
    val needsCheck: Boolean,
    val initialDecision: Decision,
    /** Shown for a fact that states none. */
    private val fallbackDay: LocalDate,
    /** The server files a lab value without a day under the document's. */
    private val filesUndatedByDocument: Boolean,
    val fields: Fields,
    val decision: Decision,
    /** The person opened the fields. */
    val isEditing: Boolean = false,
    val failure: Failure? = null,
) {
    enum class Decision { approve, reject, later }

    /** What the person can correct. Texts, because a half-typed "7," has to survive the next key. */
    data class Fields(
        /** The lab value, the condition or the medication. */
        val name: String = "",
        val resultType: LabResultType = LabResultType.numeric,
        val value: String = "",
        val valueText: String = "",
        val unit: String = "",
        val noUnit: Boolean = false,
        val dose: String = "",
        val day: LocalDate,
        /** The marker a lab value goes to; null for the name on the document. */
        val biomarkerId: String? = null,
    )

    /** Why a fact that was taken over is still here. */
    enum class Failure(private val key: String) {
        unitRequired("documents.review.failUnitRequired"),
        unitMismatch("documents.review.failUnitMismatch"),
        unknownMarker("documents.review.failUnknownMarker"),
        notSaved("documents.review.failGeneric"),
        ;

        val message: String get() = localized(key)

        companion object {
            /** The `failed[].reason` of the server. */
            fun of(reason: String): Failure = when (reason) {
                "observation.unitRequired" -> unitRequired
                "observation.unitMismatch" -> unitMismatch
                "observation.unknownBiomarker" -> unknownMarker
                else -> notSaved
            }
        }
    }

    val id: String get() = fact.id

    /** The value is kept already: taking it over again is for the person to say, never the start. */
    fun startingOpen(): DocumentFactDraft = copy(initialDecision = Decision.later, decision = Decision.later)

    /**
     * The fact as the server holds it now, after a correction went through or the
     * document was read again. What the person entered and decided stays, and the
     * next correction is measured against what the server has.
     */
    fun rebased(on: ExtractedFact): DocumentFactDraft {
        val read = fields(on, fallbackDay)
        return copy(fact = on, read = read, fields = fields.copy(biomarkerId = fields.biomarkerId ?: read.biomarkerId))
    }

    /** The lab value as the lists know it, on the day and under the marker shown here. */
    val readingKey: LabReadingKey get() = LabReadingKey(markerId = fields.biomarkerId, name = fields.name, day = fields.day.toString())

    /** Whether the person changed anything here. */
    val isTouched: Boolean get() = fields != read || decision != initialDecision

    /** The fields stand open: asked for, or needed before the fact can go. */
    val showsFields: Boolean get() = isEditing || (decision == Decision.approve && (needsCheck || failure != null || missing != null))

    // MARK: - What is missing

    enum class Missing { content, unit }

    /** What a fact still needs before it can be taken over. */
    val missing: Missing? get() = missing(fields, fact.factType)

    // MARK: - Out

    /**
     * What corrects the fact, null where it stands as read. An unsure fact is
     * always sent: that is how the person vouches for it, and the server refuses
     * it otherwise.
     *
     * Only what changed is written over the fact's own content, so a code or a
     * range the review does not show is kept, and a number that was not touched
     * keeps every digit.
     *
     * The day that stood on the screen is the day that is saved: a fact that
     * states none is sent with it wherever something is sent, and on a server that
     * would file it under today it is sent for that alone.
     */
    val correction: Map<String, HLJSONValue>?
        get() {
            val target = fields.copy(biomarkerId = read.biomarkerId)
            val statesDay = statedDay(fact) != null
            val needsDay = fact.factType == ExtractedFactType.observation && !statesDay && !filesUndatedByDocument
            if (!fact.needsReview && !needsDay && target == read) return null
            val data = fact.data.toMutableMap()
            data["factType"] = JsonPrimitive(fact.factType.rawValue)
            if (fields.name != read.name) data[nameKey(fact.factType)] = JsonPrimitive(fields.name.trimmingWhitespacesAndNewlines())
            val dayKey = dayKey(fact.factType)
            if (dayKey != null && (fields.day != read.day || !statesDay)) data[dayKey] = JsonPrimitive(fields.day.toString())
            if (fact.factType == ExtractedFactType.medicationStatement && fields.dose != read.dose) data["dose"] = text(fields.dose.trimmingWhitespacesAndNewlines())
            if (fact.factType == ExtractedFactType.observation) correctResult(data)
            return data
        }

    /** A number or words, never both: the server takes only one of them. */
    private fun correctResult(`in`: MutableMap<String, HLJSONValue>) {
        when (fields.resultType) {
            LabResultType.numeric -> {
                if (fields.value != read.value || fields.resultType != read.resultType) {
                    `in`["value"] = LocaleDecimalParser.parse(fields.value)?.let(::JsonPrimitive) ?: JsonNull
                }
                `in`["valueText"] = JsonNull
            }
            LabResultType.qualitative -> {
                `in`["value"] = JsonNull
                `in`["valueText"] = JsonPrimitive(fields.valueText.trimmingWhitespacesAndNewlines())
            }
        }
        if (fields.unit != read.unit || fields.noUnit != read.noUnit) `in`["unit"] = text(LabUnit.wire(typed = fields.unit, noUnit = fields.noUnit).orEmpty())
    }

    private fun text(value: String): HLJSONValue = if (value.isEmpty()) JsonNull else JsonPrimitive(value)

    /** The decision for the server, null while the fact is left open. [joinsSamples]: the chosen marker is of another sample than the name on the document. */
    fun wireDecision(joinsSamples: Boolean = false): DocumentFactDecision? = when (decision) {
        Decision.later -> null
        Decision.reject -> DocumentFactDecision(factId = id, action = DocumentFactDecision.Action.reject)
        Decision.approve -> {
            val chosen = fields.biomarkerId?.takeIf { it != fact.biomarkerId }
            DocumentFactDecision(
                factId = id,
                action = DocumentFactDecision.Action.approve,
                biomarkerId = chosen,
                // A urine value may go to a blood marker by hand, but its name must not send every later one there.
                rememberAlias = if (chosen != null && joinsSamples) false else null,
            )
        }
    }

    companion object {
        /**
         * [documentDay] is the day the server files a lab value under that states none
         * of its own (`reportDate`, else `documentDate`). [mixesSamples]: the marker the
         * server found is of another sample than the name on the document.
         * [filesUndatedByDocument] is false on a server that would file a value without
         * a day under the day of the confirm.
         */
        fun of(
            fact: ExtractedFact,
            documentDay: String?,
            mixesSamples: Boolean = false,
            filesUndatedByDocument: Boolean = true,
            today: LocalDate = HLClock.now().atZone(HLClock.zone()).toLocalDate(),
        ): DocumentFactDraft {
            // A condition without a day of its own starts today on the server; a lab value belongs to the day of the report.
            val fallback = documentDay?.takeIf { fact.factType == ExtractedFactType.observation }?.let(::parseDay) ?: today
            val read = fields(fact, fallback)
            val needsCheck = fact.needsReview || mixesSamples || fact.provenance?.anchored != true
            val isClear = fact.factType == ExtractedFactType.observation && !needsCheck && missing(read, fact.factType) == null
            val decision = if (isClear) Decision.approve else Decision.later
            return DocumentFactDraft(
                fact = fact, read = read, needsCheck = needsCheck, initialDecision = decision, fallbackDay = fallback,
                filesUndatedByDocument = filesUndatedByDocument, fields = read, decision = decision,
            )
        }

        /** `DocumentDetailScreen.parseDay`: the day a stored date names, whatever stands behind it. */
        fun parseDay(raw: String): LocalDate? = tryOrNull { LocalDate.parse(raw.take(10)) }

        private fun missing(`in`: Fields, of: ExtractedFactType): Missing? = when {
            `in`.name.isBlank() -> Missing.content
            of != ExtractedFactType.observation -> null
            `in`.resultType == LabResultType.qualitative -> if (`in`.valueText.isBlank()) Missing.content else null
            LocaleDecimalParser.parse(`in`.value) == null -> Missing.content
            LabUnit.wire(typed = `in`.unit, noUnit = `in`.noUnit) == null -> Missing.unit
            else -> null
        }

        /** The day the fact names itself, where it is a real one. */
        private fun statedDay(of: ExtractedFact): LocalDate? = dayKey(of.factType)?.let { of.data[it]?.stringValue }?.let(::parseDay)

        private fun fields(of: ExtractedFact, fallbackDay: LocalDate): Fields {
            val fields = Fields(
                name = of.summaryLabel.orEmpty(),
                day = statedDay(of) ?: fallbackDay,
                dose = of.data["dose"]?.stringValue.orEmpty(),
            )
            if (of.factType != ExtractedFactType.observation) return fields
            val unit = of.data["unit"]?.stringValue
            val noUnit = LabUnit.isUnity(unit)
            val lab = fields.copy(noUnit = noUnit, unit = if (noUnit) "" else unit.orEmpty(), biomarkerId = of.biomarkerId)
            val number = of.data["value"]?.numberValue
            val words = of.data["valueText"]?.stringValue
            return when {
                number != null -> lab.copy(value = LocaleFormats.current.ungroupedNumber(number, 0, 10, Locale.getDefault()))
                !words.isNullOrEmpty() -> lab.copy(resultType = LabResultType.qualitative, valueText = words)
                else -> lab
            }
        }

        private fun nameKey(type: ExtractedFactType): String = if (type == ExtractedFactType.medicationStatement) "name" else "label"

        /** The day a confirm keeps; a medication is filed without one. */
        fun dayKey(type: ExtractedFactType): String? = when (type) {
            ExtractedFactType.observation -> "effectiveDate"
            ExtractedFactType.condition -> "onsetDate"
            ExtractedFactType.medicationStatement, ExtractedFactType.unknown -> null
        }
    }
}
