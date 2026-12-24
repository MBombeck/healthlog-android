package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import kotlinx.serialization.Serializable

/**
 * `GET /api/timeline/readiness`: what each lane already carries and, for a lane
 * with a gap, the one place that would fill it. The status is the server's; the
 * app only words it.
 */
@Serializable(with = TimelineReadiness.Serializer::class)
data class TimelineReadiness(val lanes: List<Lane>) {
    /** One lane with its gaps. */
    @Serializable(with = Lane.Serializer::class)
    data class Lane(val key: String, val status: String, val gaps: List<String>) {
        @Serializable
        private data class GapKey(val key: String)

        internal object Serializer : HandWrittenCodable<Lane>("TimelineReadiness.Lane") {
            override fun init(c: KeyedDecodingContainer) = Lane(
                key = c.decode<String>("key"),
                status = c.decode<String>("status"),
                gaps = c.lenientList<GapKey>("gaps").map { it.key },
            )
        }
    }

    internal object Serializer : HandWrittenCodable<TimelineReadiness>("TimelineReadiness") {
        override fun init(c: KeyedDecodingContainer) = TimelineReadiness(c.lenientList<Lane>("lanes"))
    }
}
