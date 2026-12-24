package dev.healthlog.android.cache

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.availabilitySummaryKey

/**
 * Every length a list of readings is stored in. A write has to name each of
 * them, as with [MeasurementSeriesWindows]: a list it forgets shows the old
 * reading until it is stale.
 */
object MeasurementRecentLimits {
    val cached: List<Int> = listOf(7, 50, 60, 400, 2000)

    /** Both halves of a blood pressure in one list. No type of the server. */
    const val bloodPressurePairType = "BLOOD_PRESSURE_PAIR"

    /** Any other length comes from the server each time. */
    fun isCached(limit: Int): Boolean = limit in cached

    fun kindScopedTypes(`for`: MetricKind): List<String> = buildList {
        `for`.availabilitySummaryKey?.let { addAll(listOf(it, "$it:day")) }
        if (`for` == MetricKind.bloodPressure) add(bloodPressurePairType)
    }

    fun kindScopedKeys(`for`: MetricKind): List<CacheKey> =
        kindScopedTypes(`for`).flatMap { type -> cached.map { CacheKey.MeasurementsRecentKind(type = type, limit = it) } }

    val recentPageKeys: List<CacheKey>
        get() = cached.map { CacheKey.MeasurementsRecent(limit = it) }
}
