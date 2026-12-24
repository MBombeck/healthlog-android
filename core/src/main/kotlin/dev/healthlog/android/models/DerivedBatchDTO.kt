package dev.healthlog.android.models

import dev.healthlog.android.cache.EmptyCacheAnswer
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.decodeLossyMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** Several derived metrics in one answer. One that cannot be read drops alone. */
@Serializable(with = DerivedBatchResponse.Serializer::class)
data class DerivedBatchResponse(val metrics: Map<String, DerivedMetricDTO>) : EmptyCacheAnswer {
    override val isEmptyAnswer: Boolean
        get() = metrics.values.any { it.awaitsTodaysScore }

    internal object Serializer : HandWrittenCodable<DerivedBatchResponse>("DerivedBatchResponse") {
        override fun init(c: KeyedDecodingContainer) =
            DerivedBatchResponse(c.decodeLossyMap<DerivedMetricDTO>("metrics") ?: throw SerializationException("no metrics"))

        override fun encode(value: DerivedBatchResponse, c: KeyedEncodingContainer) = c.encode(value.metrics, "metrics")
    }
}

// inlined: awaitsTodaysScore, compositeScoreIDs: in DerivedMetricDTO, where they belong
