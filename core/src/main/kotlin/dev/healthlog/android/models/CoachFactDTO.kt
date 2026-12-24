package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import kotlinx.serialization.Serializable

/** One thing the coach remembers. */
@Serializable(with = CoachFactDTO.Serializer::class)
data class CoachFactDTO(val id: String, val category: String, val text: String, val confidence: Double, val createdAt: String) {
    internal object Serializer : HandWrittenCodable<CoachFactDTO>("CoachFactDTO") {
        override fun init(c: KeyedDecodingContainer) = CoachFactDTO(
            id = c.decode<String>("id"),
            category = c.decodeIfPresent<String>("category") ?: "",
            text = c.decode<String>("text"),
            confidence = c.decodeIfPresent<Double>("confidence") ?: 0.0,
            createdAt = c.decodeIfPresent<String>("createdAt") ?: "",
        )
    }
}

@Serializable(with = CoachFactsListResponse.Serializer::class)
data class CoachFactsListResponse(val facts: List<CoachFactDTO>) {
    internal object Serializer : HandWrittenCodable<CoachFactsListResponse>("CoachFactsListResponse") {
        override fun init(c: KeyedDecodingContainer) = CoachFactsListResponse(c.decodeIfPresent<List<CoachFactDTO>>("facts").orEmpty())
    }
}

/** False for one that is gone already, which is as good. */
@Serializable(with = CoachFactDeleteResponse.Serializer::class)
data class CoachFactDeleteResponse(val deleted: Boolean) {
    internal object Serializer : HandWrittenCodable<CoachFactDeleteResponse>("CoachFactDeleteResponse") {
        override fun init(c: KeyedDecodingContainer) = CoachFactDeleteResponse(c.decodeIfPresent<Boolean>("deleted") ?: false)
    }
}

@Serializable(with = CoachFactsClearResponse.Serializer::class)
data class CoachFactsClearResponse(val cleared: Int) {
    internal object Serializer : HandWrittenCodable<CoachFactsClearResponse>("CoachFactsClearResponse") {
        override fun init(c: KeyedDecodingContainer) = CoachFactsClearResponse(c.decodeIfPresent<Int>("cleared") ?: 0)
    }
}
