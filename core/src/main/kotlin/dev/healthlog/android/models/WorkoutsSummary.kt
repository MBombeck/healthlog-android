package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

/** Whether the page of the workouts opens with a summary, and what it counts. The person's own, and the same on the web. */
data class WorkoutsSummaryLayout(val summary: Boolean, val measure: Measure) {
    @Serializable(with = Measure.Serializer::class)
    enum class Measure(override val rawValue: String) : RawRepresentable {
        steps("steps"),
        activeMinutes("activeMinutes"),
        load("load"),
        unknown("__UNKNOWN__"),
        ;

        object Serializer : TolerantServerEnum<Measure>(Measure.entries, unknownFallback = unknown, wireVocabulary = "module list summaryMeasure")

        companion object {
            val choices: List<Measure> = listOf(steps, activeMinutes, load)
        }
    }

    /** The chosen one if the account has data for it, else the first it has. The rule of the server. */
    fun shownMeasure(available: ActivityCalendarSummary.Available): Measure? {
        val have = Measure.choices.filter { available.has(it) }
        return if (measure in have) measure else have.firstOrNull()
    }

    companion object {
        val default = WorkoutsSummaryLayout(summary = true, measure = Measure.steps)
    }
}

/** `lists.workouts` of `GET /api/settings/module-list-layout`. Null when the server does not know the list. */
@Serializable(with = WorkoutsListLayoutResponse.Serializer::class)
data class WorkoutsListLayoutResponse(val workouts: WorkoutsSummaryLayout?) {
    internal object Serializer : HandWrittenCodable<WorkoutsListLayoutResponse>("WorkoutsListLayoutResponse") {
        override fun init(c: KeyedDecodingContainer): WorkoutsListLayoutResponse {
            val list = tryOrNull { c.nestedContainer("lists").nestedContainer("workouts") } ?: return WorkoutsListLayoutResponse(null)
            val measure = tryOrNull { list.decodeIfPresent<WorkoutsSummaryLayout.Measure>("summaryMeasure") } ?: WorkoutsSummaryLayout.Measure.steps
            return WorkoutsListLayoutResponse(
                WorkoutsSummaryLayout(
                    summary = tryOrNull { list.decodeIfPresent<Boolean>("summary") } ?: true,
                    measure = if (measure == WorkoutsSummaryLayout.Measure.unknown) WorkoutsSummaryLayout.Measure.steps else measure,
                ),
            )
        }
    }
}

/** `PUT /api/settings/module-list-layout`. Only what was changed goes out, and only to a server that lists the capability. */
@ConsistentCopyVisibility
@Serializable
data class WorkoutsListLayoutPut private constructor(val version: Int, val list: String, val summary: Boolean?, val summaryMeasure: String?) {
    companion object {
        fun of(summary: Boolean? = null, summaryMeasure: WorkoutsSummaryLayout.Measure? = null) = WorkoutsListLayoutPut(
            version = 1,
            list = "workouts",
            summary = summary,
            summaryMeasure = summaryMeasure?.takeIf { it != WorkoutsSummaryLayout.Measure.unknown }?.rawValue,
        )
    }
}

/** What the summary reads of `GET /api/activity/calendar`. The app draws these figures and works out none. */
@Serializable
data class ActivityCalendarSummary(
    /** The first day of the period. */
    val start: String,
    /** What the account has data for. */
    val available: Available,
    val summary: Figures,
) {
    @Serializable(with = Available.Serializer::class)
    data class Available(val steps: Boolean, val activeMinutes: Boolean, val load: Boolean) {
        fun has(measure: WorkoutsSummaryLayout.Measure): Boolean = when (measure) {
            WorkoutsSummaryLayout.Measure.steps -> steps
            WorkoutsSummaryLayout.Measure.activeMinutes -> activeMinutes
            WorkoutsSummaryLayout.Measure.load -> load
            WorkoutsSummaryLayout.Measure.unknown -> false
        }

        internal object Serializer : HandWrittenCodable<Available>("ActivityCalendarSummary.Available") {
            override fun init(c: KeyedDecodingContainer) = Available(
                steps = tryOrNull { c.decodeIfPresent<Boolean>("steps") } == true,
                activeMinutes = tryOrNull { c.decodeIfPresent<Boolean>("activeMinutes") } == true,
                load = tryOrNull { c.decodeIfPresent<Boolean>("load") } == true,
            )
        }
    }

    @Serializable(with = Comparison.Serializer::class)
    data class Comparison(
        /** The period so far. A total of steps and minutes, a mean of the load. */
        val value: Double?,
        /** Against the usual at this point: 0.18 is 18 percent above it. */
        val change: Double?,
    ) {
        internal object Serializer : HandWrittenCodable<Comparison>("ActivityCalendarSummary.Comparison") {
            override fun init(c: KeyedDecodingContainer) = Comparison(
                value = tryOrNull { c.decodeIfPresent<Double>("value") },
                change = tryOrNull { c.decodeIfPresent<Double>("change") },
            )
        }
    }

    @Serializable(with = Figures.Serializer::class)
    data class Figures(val steps: Comparison?, val activeMinutes: Comparison?, val load: Comparison?) {
        fun comparison(measure: WorkoutsSummaryLayout.Measure): Comparison? = when (measure) {
            WorkoutsSummaryLayout.Measure.steps -> steps
            WorkoutsSummaryLayout.Measure.activeMinutes -> activeMinutes
            WorkoutsSummaryLayout.Measure.load -> load
            WorkoutsSummaryLayout.Measure.unknown -> null
        }

        internal object Serializer : HandWrittenCodable<Figures>("ActivityCalendarSummary.Figures") {
            override fun init(c: KeyedDecodingContainer) = Figures(
                steps = tryOrNull { c.decodeIfPresent<Comparison>("steps") },
                activeMinutes = tryOrNull { c.decodeIfPresent<Comparison>("activeMinutes") },
                load = tryOrNull { c.decodeIfPresent<Comparison>("load") },
            )
        }
    }
}

// omitted: ListKeys, WorkoutsKeys: the keys stand where they are read
