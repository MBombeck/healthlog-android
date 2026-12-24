package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.decodeRaw
import dev.healthlog.android.util.rounded
import kotlinx.serialization.Serializable

/**
 * The heart rate zones a health store kept with a workout: how long it stayed in
 * each one, where the zones begin and end, and who set those limits. Three to
 * nine zones, as the person, the system or the recording app chose them.
 *
 * Health Connect keeps none, so this app never sends them. It reads them where
 * an iPhone has: the source stands under the zones of a workout.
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
        /** Beats per minute; the lowest zone has no lower limit, the highest no upper one. */
        val lowBpm: Int? = null,
        val highBpm: Int? = null,
        val seconds: Int,
    )

    /** One zone as a health store names it. */
    data class Reading(val low: Double?, val high: Double?, val seconds: Double)

    /** What goes to the server with the workout. */
    fun sendable(defaults: UserDefaults = UserDefaults.standard): WorkoutHeartRateZones? =
        takeIf { KnownServerVersion.hasCapability(capability, defaults = defaults) && zones.size in sentCounts }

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

        private fun bpm(value: Double?): Int? = value?.takeIf { it.isFinite() }?.rounded()?.toInt()
    }

    internal object Serializer : HandWrittenCodable<WorkoutHeartRateZones>("WorkoutHeartRateZones") {
        override fun init(c: KeyedDecodingContainer) = WorkoutHeartRateZones(source = c.decodeRaw<Source>("source"), zones = c.decode<List<Zone>>("zones"))

        override fun encode(value: WorkoutHeartRateZones, c: KeyedEncodingContainer) {
            c.encode(value.source.rawValue, "source")
            c.encode(value.zones, "zones")
        }
    }
}
