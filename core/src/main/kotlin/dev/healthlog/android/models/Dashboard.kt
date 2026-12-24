package dev.healthlog.android.models

import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.emDashPlaceholder
import dev.healthlog.android.util.encodeDateIfPresent
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.safeServerInt
import dev.healthlog.android.util.tryDecode
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** `GET /api/dashboard/summary`: the tiles of the home page. A tile of a kind this app does not know is left out. */
@Serializable(with = DashboardSummary.Serializer::class)
data class DashboardSummary(
    val greeting: Greeting,
    val compliance: ComplianceSnapshot,
    val highlightInsight: Insight? = null,
    val metrics: List<DashboardMetric>,
    val lastUpdated: Instant? = null,
) {
    internal object Serializer : HandWrittenCodable<DashboardSummary>("DashboardSummary") {
        override fun init(c: KeyedDecodingContainer): DashboardSummary {
            if (!c.contains("metrics") || c.decodeNil("metrics")) throw SerializationException("no metrics")
            return DashboardSummary(
                greeting = c.decode<Greeting>("greeting"),
                compliance = c.decode<ComplianceSnapshot>("compliance"),
                highlightInsight = c.decodeIfPresent<Insight>("highlightInsight"),
                metrics = c.decodeLossyArray<DashboardMetric>("metrics"),
                lastUpdated = c.decodeDateIfPresent("lastUpdated"),
            )
        }

        override fun encode(value: DashboardSummary, c: KeyedEncodingContainer) {
            c.encode(value.greeting, "greeting")
            c.encode(value.compliance, "compliance")
            c.encodeIfPresent(value.highlightInsight, "highlightInsight")
            c.encode(value.metrics, "metrics")
            c.encodeDateIfPresent(value.lastUpdated, "lastUpdated")
        }
    }
}

@Serializable
data class Greeting(val salutation: String, val date: WireDate)

/** The ring of the day. */
@Serializable
data class ComplianceSnapshot(val scheduledToday: Int, val takenToday: Int) {
    /** Nothing planned is an empty ring, not a full one. */
    val ratio: Double
        get() = if (scheduledToday == 0) 0.0 else takenToday.toDouble() / scheduledToday

    /** Tells "nothing planned" from "all taken". */
    val hasSchedule: Boolean
        get() = scheduledToday > 0

    val ringAccessibilityLabel: String
        get() = if (hasSchedule) localized("Medication compliance today, %lld of %lld taken", takenToday, scheduledToday)
        else localized("Medication compliance today: nothing scheduled")
}

/** One tile. The keys of its name and unit stay beside the texts, so a stored tile speaks the language of now. */
@Serializable(with = DashboardMetric.Serializer::class)
data class DashboardMetric(
    val id: String,
    val kind: MetricKind,
    val title: String,
    /** Null: no reading of this kind yet. */
    val latestValue: Double?,
    val secondaryValue: Double?,
    val unit: String,
    val trend: TrendIndicator,
    val sparkline: List<Double>,
    val updatedAt: Instant?,
    /** The colour of the arrow. Null on a server that does not judge it. */
    val trendSentiment: TrendSentiment? = null,
    val direction: TrendVerdict? = null,
    val titleKey: String? = null,
    val unitKey: String? = null,
    /** 30 when the arrow compares this month with the last one. [deliversTrendWindow] and null: no arrow. */
    val trendWindowDays: Int? = null,
    val deliversTrendWindow: Boolean = false,
    /** On the tile of the pulse: which of the two statistics it carries. */
    val pulseMeasure: MetricKind? = null,
) {
    val displayValue: String
        get() {
            val latest = latestValue?.takeIf { it.isFinite() } ?: return emDashPlaceholder
            val secondary = secondaryValue ?: return HLNumberFormat.decimalMaximumFractionDigits(latest, 1)
            val sys = safeServerInt(latest) ?: return emDashPlaceholder
            val dia = safeServerInt(secondary) ?: return emDashPlaceholder
            return "$sys/$dia"
        }

    /** 0/77 is a gap in the data and no blood pressure. */
    val hasDisplayableBloodPressureSnapshot: Boolean
        get() = listOf(latestValue, secondaryValue).all { it != null && it.isFinite() && it > 0 }

    internal object Serializer : HandWrittenCodable<DashboardMetric>("DashboardMetric") {
        override fun init(c: KeyedDecodingContainer): DashboardMetric {
            val kind = decodeKind(c)
            val titleKey = c.decodeIfPresent<String>("titleKey")
            val unitKey = c.decodeIfPresent<String>("unitKey")
            val pulseMeasure = c.tryDecode<String>("pulseMeasure")?.let { PulseMeasureRule.kind(forWire = it) }
            return DashboardMetric(
                id = c.decode<String>("id"),
                kind = kind,
                // The server keeps the name of the pulse on a tile that carries the resting one.
                title = if (kind == MetricKind.pulse && pulseMeasure == MetricKind.restingHeartRate) PulseMeasureRule.restingTitle
                else resolve(key = titleKey, legacy = c.decodeIfPresent<String>("title")),
                latestValue = c.decodeIfPresent<Double>("latestValue"),
                secondaryValue = c.decodeIfPresent<Double>("secondaryValue"),
                unit = resolve(key = unitKey, legacy = c.decodeIfPresent<String>("unit")),
                trend = c.decode<TrendIndicator>("trend"),
                sparkline = c.decodeIfPresent<List<Double>>("sparkline").orEmpty(),
                updatedAt = c.decodeDateIfPresent("updatedAt"),
                trendSentiment = c.tryDecode<TrendSentiment>("trendSentiment"),
                direction = c.tryDecode<TrendVerdict>("direction"),
                titleKey = titleKey,
                unitKey = unitKey,
                trendWindowDays = c.tryDecode<Int>("trendWindowDays"),
                deliversTrendWindow = c.contains("trendWindowDays"),
                pulseMeasure = pulseMeasure,
            )
        }

        override fun encode(value: DashboardMetric, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.kind, "kind")
            c.encode(value.title, "title")
            c.encodeIfPresent(value.titleKey, "titleKey")
            c.encodeIfPresent(value.unitKey, "unitKey")
            c.encodeIfPresent(value.latestValue, "latestValue")
            c.encode(value.sparkline, "sparkline")
            c.encodeIfPresent(value.secondaryValue, "secondaryValue")
            c.encode(value.unit, "unit")
            c.encode(value.trend, "trend")
            c.encodeDateIfPresent(value.updatedAt, "updatedAt")
            c.encodeIfPresent(value.trendSentiment, "trendSentiment")
            c.encodeIfPresent(value.direction, "direction")
            // A null that was sent stays one, so a stored tile keeps hiding its arrow.
            if (value.deliversTrendWindow) {
                if (value.trendWindowDays == null) c.encodeNil("trendWindowDays") else c.encode(value.trendWindowDays, "trendWindowDays")
            }
            c.encodeIfPresent(value.pulseMeasure?.availabilitySummaryKey, "pulseMeasure")
        }

        private fun decodeKind(c: KeyedDecodingContainer): MetricKind {
            val raw = c.decode<String>("kind")
            return MetricKind.entries.fromRawValue(raw)
                ?: if (raw == "bmi") MetricKind.bmi else throw SerializationException("Unknown dashboard metric kind: $raw")
        }
    }

    companion object {
        /** The text of the key, else the text an older server sent. A key without a text stands for itself. */
        internal fun resolve(key: String?, legacy: String?): String {
            if (!key.isNullOrEmpty()) {
                val resolved = localized(key)
                if (resolved != key || legacy.isNullOrEmpty()) return resolved
            }
            return legacy ?: ""
        }
    }
}

/** Which way a value went, as the server says it. */
@Serializable(with = TrendIndicator.Serializer::class)
enum class TrendIndicator(override val rawValue: String) : RawRepresentable {
    up("up"),
    down("down"),
    flat("flat"),

    /** No earlier window, or a word this build does not know. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<TrendIndicator>(entries, unknownFallback = unknown, wireVocabulary = "dashboard trend")
}

// inlined: SkipUnknown, metric: `KeyedDecodingContainer.decodeLossyArray` leaves out a tile this app cannot name
