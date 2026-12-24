package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.encodeDateIfPresent
import java.time.Instant
import kotlinx.serialization.Serializable

/** `GET /api/insights/narrative`: the review of a week or a month, in the words of the server. */
@Serializable
data class NarrativeDTO(
    val period: String,
    val locale: String? = null,
    val narrative: Narrative? = null,
    /** The server writes a new one. */
    val revalidating: Boolean? = null,
) {
    /** The server sends a block about its sources as well, which no page shows. */
    @Serializable(with = Narrative.Serializer::class)
    data class Narrative(val text: String, val updatedAt: Instant?) {
        internal object Serializer : HandWrittenCodable<Narrative>("NarrativeDTO.Narrative") {
            override fun init(c: KeyedDecodingContainer) =
                Narrative(text = AIEvidenceBlock.stripped(c.decode<String>("text")), updatedAt = c.decodeDateIfPresent("updatedAt"))

            override fun encode(value: Narrative, c: KeyedEncodingContainer) {
                c.encode(value.text, "text")
                c.encodeDateIfPresent(value.updatedAt, "updatedAt")
            }
        }
    }

    enum class Period(override val rawValue: String) : RawRepresentable {
        week("week"), month("month");

        val id: String
            get() = rawValue
    }
}
