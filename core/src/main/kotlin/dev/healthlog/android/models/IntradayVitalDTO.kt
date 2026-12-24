package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** `GET /api/insights/intraday`: the oxygen or the variability over one day. */
@Serializable(with = IntradayVitalDTO.Serializer::class)
data class IntradayVitalDTO(
    val dateKey: String,
    val timezone: String,
    val kind: String,
    /** Null on a day without readings. */
    val type: String?,
    /** The one source drawn on that day. */
    val source: String?,
    val unit: String?,
    val bucketMinutes: Int,
    val resolution: String,
    val series: List<IntradayPulseDTO.Bucket>,
) {
    /** The raw value is what the request names. */
    enum class Kind(override val rawValue: String) : RawRepresentable {
        spo2("spo2"), hrv("hrv");

        val metric: MetricKind
            get() = when (this) {
                spo2 -> MetricKind.spo2
                hrv -> MetricKind.hrv
            }

        companion object {
            /** Null for a page without such a day. */
            fun of(metric: MetricKind): Kind? = entries.firstOrNull { it.metric == metric }
        }
    }

    enum class HRVStatistic { sdnn, rmssd }

    val hrvStatistic: HRVStatistic?
        get() = when (type) {
            "HEART_RATE_VARIABILITY" -> HRVStatistic.sdnn
            "HRV_RMSSD" -> HRVStatistic.rmssd
            else -> null
        }

    val hasCurve: Boolean
        get() = series.size >= minimumBuckets

    /** In the form of the pulse, whose drawing it shares. */
    val chartDay: IntradayPulseDTO
        get() = IntradayPulseDTO(
            dateKey = dateKey,
            timezone = timezone,
            bucketMinutes = bucketMinutes,
            series = series,
            baseline = null,
            baselineSource = IntradayPulseDTO.BaselineSource.none.rawValue,
            tension = null,
            resolution = resolution,
        )

    internal object Serializer : HandWrittenCodable<IntradayVitalDTO>("IntradayVitalDTO") {
        override fun init(c: KeyedDecodingContainer) = IntradayVitalDTO(
            dateKey = c.decode<String>("dateKey"),
            timezone = c.tryDecode<String>("timezone") ?: "",
            kind = c.tryDecode<String>("kind") ?: "",
            type = c.tryDecode<String>("type"),
            source = c.tryDecode<String>("source"),
            unit = c.tryDecode<String>("unit"),
            bucketMinutes = c.tryDecode<Int>("bucketMinutes") ?: 10,
            resolution = c.tryDecode<String>("resolution") ?: IntradayPulseDTO.Resolution.tenMin.rawValue,
            series = c.tryDecode<List<IntradayPulseDTO.Bucket>>("series").orEmpty(),
        )
    }

    companion object {
        /** Fewer make no curve. */
        const val minimumBuckets = 3
    }
}
