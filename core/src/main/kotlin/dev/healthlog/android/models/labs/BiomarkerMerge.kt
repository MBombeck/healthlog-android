package dev.healthlog.android.models.labs

import dev.healthlog.android.models.TolerantServerEnum
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** `POST /api/biomarkers/{id}/merge`; the marker of the path is the one that stays. Only where the server offers it. */
@Serializable
data class BiomarkerMergeRequest(val sourceIds: List<String>, val dryRun: Boolean) {
    companion object {
        /** More than these at once are refused. */
        const val maxSources = 10
    }
}

/** The merge, or what it would do. The counts and every refusal are the server's. */
@Serializable(with = BiomarkerMergeResult.Serializer::class)
data class BiomarkerMergeResult(
    val dryRun: Boolean,
    val target: BiomarkerDTO? = null,
    val sources: List<Source>,
    val movedReadings: Int,
    val convertedReadings: Int,
    val aliasesAdded: List<String> = emptyList(),
    /** Null on a dry run. */
    val mergeId: String? = null,
    /** The panel the marker that stays takes over, having had none. */
    val adoptedPanel: String? = null,
) {
    @Serializable(with = Source.Serializer::class)
    data class Source(
        val id: String,
        val name: String,
        val unit: String,
        val readingCount: Int,
        val conversion: Conversion,
        /** Why its readings cannot be converted. */
        val refusal: String? = null,
    ) {
        internal object Serializer : HandWrittenCodable<Source>("BiomarkerMergeResult.Source") {
            override fun init(c: KeyedDecodingContainer) = Source(
                id = c.decode<String>("id"),
                name = tryOrNull { c.decodeIfPresent<String>("name") } ?: "",
                unit = tryOrNull { c.decodeIfPresent<String>("unit") } ?: "",
                readingCount = tryOrNull { c.decodeIfPresent<Int>("readingCount") } ?: 0,
                conversion = tryOrNull { c.decodeIfPresent<Conversion>("conversion") } ?: Conversion.unknown,
                refusal = tryOrNull { c.decodeIfPresent<String>("refusal") },
            )
        }
    }

    @Serializable(with = Conversion.Serializer::class)
    enum class Conversion(override val rawValue: String) : RawRepresentable {
        none("none"),
        converted("converted"),
        refused("refused"),
        unknown("__UNKNOWN__"),
        ;

        object Serializer :
            TolerantServerEnum<Conversion>(Conversion.entries, unknownFallback = unknown, wireVocabulary = "biomarker merge conversion")
    }

    /** The server would refuse it, so it cannot be confirmed. */
    val hasRefusal: Boolean
        get() = sources.any { it.conversion == Conversion.refused || it.conversion == Conversion.unknown }

    internal object Serializer : HandWrittenCodable<BiomarkerMergeResult>("BiomarkerMergeResult") {
        override fun init(c: KeyedDecodingContainer) = BiomarkerMergeResult(
            dryRun = tryOrNull { c.decodeIfPresent<Boolean>("dryRun") } ?: false,
            target = tryOrNull { c.decodeIfPresent<BiomarkerDTO>("target") },
            sources = tryOrNull { c.decodeIfPresent<List<Source>>("sources") }.orEmpty(),
            movedReadings = tryOrNull { c.decodeIfPresent<Int>("movedReadings") } ?: 0,
            convertedReadings = tryOrNull { c.decodeIfPresent<Int>("convertedReadings") } ?: 0,
            aliasesAdded = tryOrNull { c.decodeIfPresent<List<String>>("aliasesAdded") }.orEmpty(),
            mergeId = tryOrNull { c.decodeIfPresent<String>("mergeId") },
            adoptedPanel = tryOrNull { c.decodeIfPresent<String>("adoptedPanel") }?.trimmingWhitespacesAndNewlines()?.ifEmpty { null },
        )
    }
}
