package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable

/** On a night the server put together from a summary: the order another device recorded of the same sleep. */
@Serializable(with = SleepNightTimeline.Serializer::class)
data class SleepNightTimeline(
    val source: String?,
    val deviceType: String? = null,
    val start: Instant,
    val end: Instant,
    /** Of this order. The night itself counts none. */
    val awakenings: Int?,
    val segments: List<SleepSegment>,
) {
    internal object Serializer : HandWrittenCodable<SleepNightTimeline>("SleepNightTimeline") {
        override fun init(c: KeyedDecodingContainer) = SleepNightTimeline(
            source = c.tryDecode<String>("source"),
            deviceType = c.tryDecode<String>("deviceType"),
            start = c.decodeDate("start"),
            end = c.decodeDate("end"),
            awakenings = tryOrNull { SleepRhythmDecoding.minutes(c, "awakenings") },
            segments = c.decodeLossyArray<SleepSegment>("segments"),
        )
    }
}
