package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder

/**
 * The heart rate zones a health store kept with a workout: how long it stayed in
 * each one, where the zones begin and end, and who set those limits. Three to
 * nine zones, as the person, the system or the recording app chose them.
 *
 * Health Connect keeps none, so this app never sends them. It reads them in
 * `GET /api/workouts/{id}` (server 1.51.0), where an iPhone sent them.
 */
@Serializable(with = WorkoutHeartRateZones.Serializer::class)
data class WorkoutHeartRateZones(val source: Source, val zones: List<Zone>) {
    enum class Source(override val rawValue: String) : RawRepresentable {
        /** The system worked the limits out. */
        system("system"),

        /** The person set them. */
        user("user"),

        /** The app that recorded the workout set them. */
        app("app"),
    }

    @Serializable
    data class Zone(
        /** 1 is the lowest. */
        val zone: Int,
        /** Beats per minute; the lowest zone has no lower limit, the highest no upper one. One decimal, as the server keeps them. */
        val lowBpm: Double? = null,
        val highBpm: Double? = null,
        val seconds: Int,
    )

    /** One zone as a health store names it. */
    data class Reading(val low: Double?, val high: Double?, val seconds: Double)

    /** What goes to the server with the workout. Zones it would refuse stay here, and the workout goes out without them. */
    fun sendable(defaults: UserDefaults = UserDefaults.standard): WorkoutHeartRateZones? =
        takeIf { KnownServerVersion.hasCapability(capability, defaults = defaults) && isWellFormed }

    /** The rules of the server: none ends under its beginning or begins under the end of the one before. The same limit twice is fine. */
    private val isWellFormed: Boolean
        get() {
            if (zones.size !in sentCounts || zones.any { it.seconds !in 0..604_800 }) return false
            val limits = zones.flatMap { listOfNotNull(it.lowBpm, it.highBpm) }
            return (listOf(0.0) + limits).zipWithNext().all { (before, after) -> after >= before } && limits.all { it <= 300 }
        }

    companion object {
        const val capability = "workout.heart-rate-zones"

        /** A workout outside of it goes out without its zones instead of failing the batch it is in. */
        val sentCounts = 3..9

        /** [readings] from the lowest zone up. Null when no time was spent in any of them: then there is nothing to show and nothing to send. */
        fun of(source: Source, readings: List<Reading>): WorkoutHeartRateZones? {
            if (readings.none { it.seconds > 0 } || !readings.all { it.seconds.isFinite() && it.seconds >= 0 }) return null
            return WorkoutHeartRateZones(
                source = source,
                zones = readings.mapIndexed { index, reading ->
                    Zone(zone = index + 1, lowBpm = bpm(reading.low), highBpm = bpm(reading.high), seconds = reading.seconds.rounded().toInt())
                },
            )
        }

        /** A limit of 0 is no limit: a health store may write the open end that way. */
        private fun bpm(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 }?.let { (it * 10).rounded() / 10 }
    }

    internal object Serializer : HandWrittenCodable<WorkoutHeartRateZones>("WorkoutHeartRateZones") {
        override fun init(c: KeyedDecodingContainer) = WorkoutHeartRateZones(source = c.decodeRaw<Source>("source"), zones = c.decode<List<Zone>>("zones"))

        override fun encode(value: WorkoutHeartRateZones, c: KeyedEncodingContainer) {
            c.encode(value.source.rawValue, "source")
            c.encode(value.zones, "zones")
        }
    }

    /** Zones the app cannot read cost the zones, never the workout around them. */
    @OptIn(ExperimentalSerializationApi::class)
    internal object Tolerant : KSerializer<WorkoutHeartRateZones?> {
        override val descriptor = Serializer.descriptor.nullable

        override fun deserialize(decoder: Decoder): WorkoutHeartRateZones? {
            val input = decoder as JsonDecoder
            val element = input.decodeJsonElement()
            return tryOrNull { input.json.decodeFromJsonElement(Serializer, element) }
        }

        override fun serialize(encoder: Encoder, value: WorkoutHeartRateZones?) = encoder.encodeNullableSerializableValue(Serializer, value)
    }
}

// omitted: listed: a batch of workouts comes with the sync module; Health Connect keeps no zones
// inlined: decodeIfPresent: Tolerant
