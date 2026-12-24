package dev.healthlog.android.models.illness

import dev.healthlog.android.models.RelatedLinks
import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

// What `/api/illness` reads and takes. The findings of an episode are computed
// by the server and only drawn here. They look back; nothing on these pages
// foretells, diagnoses or advises. A date stays the text it came as.

@Serializable(with = IllnessType.Serializer::class)
enum class IllnessType(override val rawValue: String) : RawRepresentable {
    infection("INFECTION"),
    allergy("ALLERGY"),
    injury("INJURY"),
    mentalHealth("MENTAL_HEALTH"),
    autoimmune("AUTOIMMUNE"),
    chronic("CHRONIC"),
    other("OTHER"),
    ;

    val id: String
        get() = rawValue

    object Serializer : TolerantServerEnum<IllnessType>(IllnessType.entries, unknownFallback = other, wireVocabulary = "IllnessType")
}

@Serializable(with = IllnessLifecycle.Serializer::class)
enum class IllnessLifecycle(override val rawValue: String) : RawRepresentable {
    acute("ACUTE"),
    chronicOngoing("CHRONIC_ONGOING"),
    recurring("RECURRING"),
    flare("FLARE"),

    /** A course this app does not know. It claims nothing and is shown neutrally. */
    unknown("UNKNOWN"),
    ;

    val id: String
        get() = rawValue

    /** The server refuses to end one that is chronic and ongoing. */
    val isResolvable: Boolean
        get() = this != chronicOngoing

    companion object {
        /** The courses a person can pick. */
        val allCases: List<IllnessLifecycle> = listOf(acute, chronicOngoing, recurring, flare)
    }

    object Serializer : TolerantServerEnum<IllnessLifecycle>(IllnessLifecycle.entries, unknownFallback = unknown, wireVocabulary = "IllnessLifecycle")
}

@Serializable(with = IllnessEpisodeDTO.Serializer::class)
data class IllnessEpisodeDTO(
    val id: String,
    val label: String,
    val type: IllnessType,
    val lifecycle: IllnessLifecycle,
    val onsetAt: String,
    /** Null while the episode runs. */
    val resolvedAt: String?,
    val parentConditionId: String?,
    val note: String?,
    val createdAt: String,
    val updatedAt: String,
    /** Only the read of a single episode carries it. */
    val related: RelatedLinks? = null,
) {
    val isActive: Boolean
        get() = resolvedAt.isNullOrEmpty()

    internal object Serializer : HandWrittenCodable<IllnessEpisodeDTO>("IllnessEpisodeDTO") {
        override fun init(c: KeyedDecodingContainer) = IllnessEpisodeDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            label = c.decodeIfPresent<String>("label") ?: "",
            type = c.decodeIfPresent<IllnessType>("type") ?: IllnessType.other,
            lifecycle = c.decodeIfPresent<IllnessLifecycle>("lifecycle") ?: IllnessLifecycle.unknown,
            onsetAt = c.decodeIfPresent<String>("onsetAt") ?: "",
            resolvedAt = c.decodeIfPresent<String>("resolvedAt"),
            parentConditionId = c.decodeIfPresent<String>("parentConditionId"),
            note = c.decodeIfPresent<String>("note"),
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
            related = tryOrNull { c.decodeIfPresent<RelatedLinks>("related") },
        )
    }
}

/** A symptom of a logged day: the key of the catalogue and, if it was graded, 1 to 3. */
@Serializable(with = IllnessSymptom.Serializer::class)
class IllnessSymptom(val key: String, severity: Int? = null) {
    val severity: Int? = clampSeverity(severity)
    val id: String
        get() = key

    override fun equals(other: Any?): Boolean = other is IllnessSymptom && key == other.key && severity == other.severity
    override fun hashCode(): Int = 31 * key.hashCode() + (severity ?: 0)
    override fun toString(): String = "IllnessSymptom($key, $severity)"

    companion object {
        val severityRange = 1..3

        /** Zero is "there", without a grade. */
        private fun clampSeverity(raw: Int?): Int? = raw?.takeIf { it > 0 }?.coerceIn(severityRange)
    }

    internal object Serializer : HandWrittenCodable<IllnessSymptom>("IllnessSymptom") {
        override fun init(c: KeyedDecodingContainer) =
            IllnessSymptom(key = c.decodeIfPresent<String>("key") ?: "", severity = c.decodeIfPresent<Int>("severity"))

        override fun encode(value: IllnessSymptom, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encodeIfPresent(value.severity, "severity")
        }
    }
}

/** One logged day of an episode. [date] is `YYYY-MM-DD`. */
@Serializable(with = IllnessDayLogDTO.Serializer::class)
data class IllnessDayLogDTO(
    val id: String,
    val episodeId: String,
    val date: String,
    val functionalImpact: Int?,
    val feverC: Double?,
    val symptoms: List<IllnessSymptom>,
    val note: String?,
    val updatedAt: String,
) {
    internal object Serializer : HandWrittenCodable<IllnessDayLogDTO>("IllnessDayLogDTO") {
        override fun init(c: KeyedDecodingContainer) = IllnessDayLogDTO(
            id = c.decodeIfPresent<String>("id") ?: "",
            episodeId = c.decodeIfPresent<String>("episodeId") ?: "",
            date = c.decodeIfPresent<String>("date") ?: "",
            functionalImpact = c.decodeIfPresent<Int>("functionalImpact"),
            feverC = c.decodeIfPresent<Double>("feverC"),
            symptoms = c.decodeIfPresent<List<IllnessSymptom>>("symptoms") ?: emptyList(),
            note = c.decodeIfPresent<String>("note"),
            updatedAt = c.decodeIfPresent<String>("updatedAt") ?: "",
        )
    }
}

/** The day log of one date. A day without one answers with nothing, and then the whole envelope arrives here. */
@Serializable(with = IllnessDayLogNullable.Serializer::class)
data class IllnessDayLogNullable(val dayLog: IllnessDayLogDTO?) {
    internal object Serializer : HandWrittenCodable<IllnessDayLogNullable>("IllnessDayLogNullable") {
        override fun init(c: KeyedDecodingContainer): IllnessDayLogNullable {
            if (c.contains("data")) return IllnessDayLogNullable(c.decodeIfPresent<IllnessDayLogDTO>("data"))
            return IllnessDayLogNullable(tryOrNull { c.json.decodeFromJsonElement(IllnessDayLogDTO.serializer(), c.values) })
        }
    }
}

/** Every logged day of an episode. */
@Serializable(with = IllnessDayLogList.Serializer::class)
data class IllnessDayLogList(val dayLogs: List<IllnessDayLogDTO>, val meta: Meta) {
    @Serializable(with = MetaSerializer::class)
    data class Meta(val total: Int, val limit: Int, val offset: Int)

    internal object MetaSerializer : HandWrittenCodable<Meta>("IllnessDayLogList.Meta") {
        override fun init(c: KeyedDecodingContainer) = Meta(
            total = c.decodeIfPresent<Int>("total") ?: 0,
            limit = c.decodeIfPresent<Int>("limit") ?: 0,
            offset = c.decodeIfPresent<Int>("offset") ?: 0,
        )
    }

    internal object Serializer : HandWrittenCodable<IllnessDayLogList>("IllnessDayLogList") {
        override fun init(c: KeyedDecodingContainer) = IllnessDayLogList(
            dayLogs = c.decodeIfPresent<List<IllnessDayLogDTO>>("dayLogs") ?: emptyList(),
            meta = c.decodeIfPresent<Meta>("meta") ?: Meta(total = 0, limit = 0, offset = 0),
        )
    }
}

@Serializable(with = DeleteIllnessEpisodeResult.Serializer::class)
data class DeleteIllnessEpisodeResult(val deleted: Boolean) {
    internal object Serializer : HandWrittenCodable<DeleteIllnessEpisodeResult>("DeleteIllnessEpisodeResult") {
        override fun init(c: KeyedDecodingContainer) = DeleteIllnessEpisodeResult(tryOrNull { c.decodeIfPresent<Boolean>("deleted") } ?: false)
    }
}

/** `POST /api/illness/episodes`. */
@Serializable
data class IllnessEpisodeCreate(
    val label: String,
    val type: IllnessType,
    val lifecycle: IllnessLifecycle? = null,
    val onsetAt: String? = null,
    val resolvedAt: String? = null,
    val parentConditionId: String? = null,
    val note: String? = null,
)

/** `PATCH /api/illness/episodes/{id}`. The last three always go along: null clears them. */
@Serializable(with = IllnessEpisodePatch.Serializer::class)
data class IllnessEpisodePatch(
    val label: String? = null,
    val type: IllnessType? = null,
    val lifecycle: IllnessLifecycle? = null,
    val onsetAt: String? = null,
    val resolvedAt: String? = null,
    val parentConditionId: String? = null,
    val note: String? = null,
) {
    internal object Serializer : HandWrittenCodable<IllnessEpisodePatch>("IllnessEpisodePatch") {
        override fun init(c: KeyedDecodingContainer) = IllnessEpisodePatch(
            label = c.decodeIfPresent<String>("label"),
            type = c.decodeIfPresent<IllnessType>("type"),
            lifecycle = c.decodeIfPresent<IllnessLifecycle>("lifecycle"),
            onsetAt = c.decodeIfPresent<String>("onsetAt"),
            resolvedAt = c.decodeIfPresent<String>("resolvedAt"),
            parentConditionId = c.decodeIfPresent<String>("parentConditionId"),
            note = c.decodeIfPresent<String>("note"),
        )

        override fun encode(value: IllnessEpisodePatch, c: KeyedEncodingContainer) {
            c.encodeIfPresent(value.label, "label")
            c.encodeIfPresent(value.type, "type")
            c.encodeIfPresent(value.lifecycle, "lifecycle")
            c.encodeIfPresent(value.onsetAt, "onsetAt")
            c.encodeOrNil(value.resolvedAt, "resolvedAt")
            c.encodeOrNil(value.parentConditionId, "parentConditionId")
            c.encodeOrNil(value.note, "note")
        }
    }
}

/** `encode` of an optional: an explicit null, where `encodeIfPresent` leaves the key out. */
internal inline fun <reified T : Any> KeyedEncodingContainer.encodeOrNil(value: T?, forKey: String) =
    if (value == null) encodeNil(forKey) else encode(value, forKey)

/** `PATCH /api/illness/episodes/{id}/resolve`. Without a moment the server takes its own now. */
@Serializable
data class IllnessResolveBody(val resolvedAt: String? = null)

/** `POST /api/illness/episodes/{id}/day-logs`: the whole day, so what can be cleared always goes along. */
@Serializable(with = IllnessDayLogUpsert.Serializer::class)
data class IllnessDayLogUpsert(
    val date: String,
    val functionalImpact: Int? = null,
    val feverC: Double? = null,
    val symptoms: List<IllnessSymptom> = emptyList(),
    val note: String? = null,
    val loggedAt: String? = null,
) {
    internal object Serializer : HandWrittenCodable<IllnessDayLogUpsert>("IllnessDayLogUpsert") {
        override fun init(c: KeyedDecodingContainer) = IllnessDayLogUpsert(
            date = c.decode<String>("date"),
            functionalImpact = c.decodeIfPresent<Int>("functionalImpact"),
            feverC = c.decodeIfPresent<Double>("feverC"),
            symptoms = c.decode<List<IllnessSymptom>>("symptoms"),
            note = c.decodeIfPresent<String>("note"),
            loggedAt = c.decodeIfPresent<String>("loggedAt"),
        )

        override fun encode(value: IllnessDayLogUpsert, c: KeyedEncodingContainer) {
            c.encode(value.date, "date")
            // A key that is missing means "as it was" to the server.
            c.encodeOrNil(value.functionalImpact, "functionalImpact")
            c.encodeOrNil(value.feverC, "feverC")
            c.encode(value.symptoms, "symptoms")
            c.encodeOrNil(value.note, "note")
            c.encodeIfPresent(value.loggedAt, "loggedAt")
        }
    }
}

/** A symptom of the catalogue the server knows. [labelKey] is a key of the texts. */
data class IllnessSymptomCatalogEntry(val key: String, val labelKey: String, val icon: String) {
    val id: String
        get() = key
}

object IllnessSymptomCatalog {
    val all: List<IllnessSymptomCatalogEntry> = listOf(
        IllnessSymptomCatalogEntry("runny_nose", "illness.symptom.runnyNose", "drop"),
        IllnessSymptomCatalogEntry("stuffy_nose", "illness.symptom.stuffyNose", "wind"),
        IllnessSymptomCatalogEntry("sneezing", "illness.symptom.sneezing", "humidity"),
        IllnessSymptomCatalogEntry("sore_throat", "illness.symptom.soreThroat", "flame"),
        IllnessSymptomCatalogEntry("cough", "illness.symptom.cough", "megaphone"),
        IllnessSymptomCatalogEntry("headache", "illness.symptom.headache", "brain.head.profile"),
        IllnessSymptomCatalogEntry("body_aches", "illness.symptom.bodyAches", "figure.walk"),
        IllnessSymptomCatalogEntry("fatigue", "illness.symptom.fatigue", "battery.25"),
    )

    fun entry(`for`: String): IllnessSymptomCatalogEntry? = all.firstOrNull { it.key == `for` }
}
