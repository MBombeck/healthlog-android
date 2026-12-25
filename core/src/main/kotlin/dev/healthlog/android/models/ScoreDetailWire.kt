package dev.healthlog.android.models

import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.tryDecode
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** The page of one score on one day: what counted, how much, against what is usual, and how the number is made. */
@Serializable(with = ScoreDetail.Serializer::class)
data class ScoreDetail(
    val metric: String,
    val day: String,
    /** The last day the picker reaches. */
    val today: String,
    val score: Double?,
    val band: String?,
    /** Parts that counted, of the parts there are. */
    val present: Int = 0,
    val required: Int = 0,
    val mean30: Double? = null,
    /** Parts held back for safety on that day. */
    val withheld: List<String> = emptyList(),
    /** Heaviest first. */
    val components: List<Component> = emptyList(),
    /** Oldest first. A day without a score is not there. */
    val days: List<ScoreDayPoint> = emptyList(),
    val method: ScoreMethod = ScoreMethod(),
) {
    /** What a part was scored from. [label] stands where one number cannot say it, as for a blood pressure. */
    @Serializable(with = Observed.Serializer::class)
    data class Observed(val value: Double?, val unit: String?, val asOf: String? = null, val label: String? = null) {
        internal object Serializer : HandWrittenCodable<Observed>("ScoreDetail.Observed", readsAnything = true) {
            override fun init(c: KeyedDecodingContainer) =
                Observed(c.tryDecode<Double>("value"), c.tryDecode<String>("unit"), c.tryDecode<String>("asOf"), c.tryDecode<String>("label"))
        }
    }

    @Serializable(with = Component.Serializer::class)
    data class Component(
        val key: String,
        /** 0 to 100 on that day. */
        val value: Double?,
        /** Its share, 0 to 1. Null when a past day does not tell. */
        val weight: Double? = null,
        val observed: Observed? = null,
        /** In the unit of [observed]. */
        val usual: Double? = null,
        /** The page of the web app with the readings behind it. */
        val valuesRoute: String? = null,
        /** The name of the part in the language of the answer. */
        val label: String? = null,
    ) {
        val id: String
            get() = key

        internal object Serializer : HandWrittenCodable<Component>("ScoreDetail.Component", readsAnything = true) {
            override fun init(c: KeyedDecodingContainer) = Component(
                key = c.tryDecode<String>("key") ?: "",
                value = c.tryDecode<Double>("value"),
                weight = c.tryDecode<Double>("weight"),
                observed = c.tryDecode<Observed>("observed"),
                usual = tryOrNull { c.nestedContainer("usual").decodeIfPresent<Double>("value") },
                valuesRoute = c.tryDecode<String>("valuesRoute"),
                label = c.tryDecode<String>("label"),
            )
        }
    }

    internal object Serializer : HandWrittenCodable<ScoreDetail>("ScoreDetail") {
        override fun init(c: KeyedDecodingContainer): ScoreDetail {
            val day = c.decode<String>("day")
            val coverage = tryOrNull {
                val block = c.nestedContainer("coverage")
                (block.decodeIfPresent<Int>("present") ?: 0) to (block.decodeIfPresent<Int>("required") ?: 0)
            }
            return ScoreDetail(
                metric = c.tryDecode<String>("metric") ?: "",
                day = day,
                today = c.tryDecode<String>("today") ?: day,
                score = c.tryDecode<Double>("score"),
                band = c.tryDecode<String>("band"),
                present = coverage?.first ?: 0,
                required = coverage?.second ?: 0,
                mean30 = tryOrNull { c.nestedContainer("comparison").decodeIfPresent<Double>("mean30") },
                withheld = c.tryDecode<List<String>>("withheld").orEmpty(),
                components = c.lossy<Component>("components").filter { it.key.isNotEmpty() },
                days = c.lossy<ScoreDayPoint>("days"),
                method = c.tryDecode<ScoreMethod>("method") ?: ScoreMethod(),
            )
        }
    }
}

/** The answer of the route, read for the page alone. */
@Serializable(with = ScoreDetailEnvelope.Serializer::class)
data class ScoreDetailEnvelope(val detail: ScoreDetail?) {
    internal object Serializer : HandWrittenCodable<ScoreDetailEnvelope>("ScoreDetailEnvelope") {
        override fun init(c: KeyedDecodingContainer) = ScoreDetailEnvelope(c.tryDecode<ScoreDetail>("detail"))
    }
}

/** How a score is made, for the rows of "Berechnung". */
@Serializable(with = ScoreMethod.Serializer::class)
data class ScoreMethod(
    /** `computed`, `estimate` or `device`. */
    val origin: String? = null,
    val inputs: List<Input> = emptyList(),
    /** Best first; none for the number of a device. */
    val criteria: List<Criterion> = emptyList(),
    val minimum: Minimum? = null,
    val standard: Standard? = null,
) {
    /** The last [count] days or nights, against a usual of [against] days. */
    @Serializable
    data class Window(val unit: String, val count: Int, val against: Int? = null)

    @Serializable(with = Input.Serializer::class)
    data class Input(val key: String, val weight: Double? = null, val window: Window? = null, val label: String? = null) {
        internal object Serializer : HandWrittenCodable<Input>("ScoreMethod.Input", readsAnything = true) {
            override fun init(c: KeyedDecodingContainer) =
                Input(key = c.tryDecode<String>("key") ?: "", weight = c.tryDecode<Double>("weight"), window = c.tryDecode<Window>("window"), label = c.tryDecode<String>("label"))
        }
    }

    @Serializable(with = Criterion.Serializer::class)
    data class Criterion(val min: Double, val max: Double, val band: String) {
        internal object Serializer : HandWrittenCodable<Criterion>("ScoreMethod.Criterion") {
            override fun init(c: KeyedDecodingContainer): Criterion {
                val range = c.nestedContainer("range")
                return Criterion(min = range.decode<Double>("min"), max = range.decode<Double>("max"), band = c.decode<String>("band"))
            }
        }

        companion object {
            /** The served band that holds the number as the row shows it, in whole points. */
            fun band(of: Double, `in`: List<Criterion>): String? {
                val shown = of.rounded()
                return `in`.firstOrNull { shown >= it.min && shown <= it.max }?.band
            }
        }
    }

    @Serializable
    data class Minimum(val count: Int, val of: Int)

    @Serializable
    data class Standard(val name: String, val url: String)

    internal object Serializer : HandWrittenCodable<ScoreMethod>("ScoreMethod", readsAnything = true) {
        override fun init(c: KeyedDecodingContainer) = ScoreMethod(
            origin = c.tryDecode<String>("origin"),
            inputs = c.lossy<Input>("inputs").filter { it.key.isNotEmpty() },
            criteria = c.lossy<Criterion>("criteria"),
            minimum = c.tryDecode<Minimum>("minimum"),
            standard = c.tryDecode<Standard>("standard"),
        )
    }
}

/** One stored day of a score. */
@Serializable(with = ScoreDayPoint.Serializer::class)
data class ScoreDayPoint(val day: String, val value: Double) {
    internal object Serializer : HandWrittenCodable<ScoreDayPoint>("ScoreDayPoint") {
        override fun init(c: KeyedDecodingContainer) = ScoreDayPoint(day = c.decode<String>("day"), value = c.decode<Double>("value"))
    }
}

/** Oldest first, whatever the order of the answer. */
val ScoreHistoryEnvelope.dayPoints: List<ScoreDayPoint>
    get() = points.sortedBy { it.day }.map { ScoreDayPoint(day = it.day, value = it.value) }

// inlined: Lenient: `lossy`
