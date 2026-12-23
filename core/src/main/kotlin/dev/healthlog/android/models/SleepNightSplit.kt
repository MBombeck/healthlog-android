package dev.healthlog.android.models

import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** What a day's sleep is made of: the night and its naps, exactly as sent. */
@ConsistentCopyVisibility
@Serializable
data class SleepNightSplit private constructor(
    /** Null on a day of naps alone. */
    val mainAsleepMinutes: Double? = null,
    val napCount: Int,
    val napAsleepMinutes: Double,
) {
    val hasNaps: Boolean
        get() = napCount > 0 || napAsleepMinutes > 0

    val isNapsOnly: Boolean
        get() = mainAsleepMinutes == null && hasNaps

    companion object {
        operator fun invoke(mainAsleepMinutes: Double?, napCount: Int, napAsleepMinutes: Double): SleepNightSplit =
            SleepNightSplit(mainAsleepMinutes, maxOf(0, napCount), maxOf(0.0, napAsleepMinutes))

        /** Swift: `init?(sleepRowFrom:)`. A broken field is missing; without any there is no split at all. */
        internal fun of(sleepRowFrom: KeyedDecodingContainer): SleepNightSplit? {
            val main = tryOrNull { sleepRowFrom.decodeIfPresent<Double>("mainAsleepMinutes") }
            val count = tryOrNull { sleepRowFrom.decodeIfPresent<Int>("napCount") }
            val naps = tryOrNull { sleepRowFrom.decodeIfPresent<Double>("napAsleepMinutes") }
            if (main == null && count == null && naps == null) return null
            return invoke(mainAsleepMinutes = main, napCount = count ?: 0, napAsleepMinutes = naps ?: 0.0)
        }
    }
}
