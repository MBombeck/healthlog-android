package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.Serializable

/** `GET /api/insights/pulse/intraday`: the pulse over one day. */
@Serializable
data class IntradayPulseDTO(
    val dateKey: String,
    /** The clock of the minutes below. */
    val timezone: String,
    val bucketMinutes: Int,
    /** A time that is missing is a gap. */
    val series: List<Bucket>,
    /** The usual pulse at rest: a line, never a point. */
    val baseline: Double? = null,
    val baselineSource: String,
    /** A stretch where the pulse was raised at rest. Null on most days. */
    val tension: TensionWindow? = null,
    val resolution: String,
) {
    @Serializable
    data class Bucket(
        /** Minutes since midnight. */
        val startMinute: Int,
        val mean: Double,
        val count: Int,
        val min: Double? = null,
        val max: Double? = null,
    ) {
        val id: Int
            get() = startMinute
    }

    /** It describes and explains nothing. */
    @Serializable
    data class TensionWindow(
        val startMinute: Int,
        val endMinute: Int,
        val partOfDay: String,
        val meanHr: Double,
        val baseline: Double,
        /** The variability said the same. */
        val hrvConfirmed: Boolean,
    ) {
        val part: PartOfDay
            get() = PartOfDay.entries.fromRawValue(partOfDay) ?: PartOfDay.unknown
    }

    enum class BaselineSource(override val rawValue: String) : RawRepresentable {
        resting("resting"), proxy("proxy"), none("none"), unknown("unknown")
    }

    enum class Resolution(override val rawValue: String) : RawRepresentable { tenMin("tenMin"), hourly("hourly"), unknown("unknown") }

    enum class PartOfDay(override val rawValue: String) : RawRepresentable {
        morning("morning"), afternoon("afternoon"), evening("evening"), night("night"), unknown("unknown")
    }

    val source: BaselineSource
        get() = BaselineSource.entries.fromRawValue(baselineSource) ?: BaselineSource.unknown

    val grain: Resolution
        get() = Resolution.entries.fromRawValue(resolution) ?: Resolution.unknown

    /** Only a number the server also says the origin of. */
    val drawableBaseline: Double?
        get() = baseline.takeIf { source != BaselineSource.none && source != BaselineSource.unknown }

    val hasContent: Boolean
        get() = series.isNotEmpty()
}
