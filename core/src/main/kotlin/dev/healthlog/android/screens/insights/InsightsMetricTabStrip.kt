package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.util.localized

/**
 * The pages of the insights that show more than one metric. Each has a place of
 * its own in the layout the server keeps, so its place in the strip is chosen
 * like that of a metric.
 */
enum class InsightsSpecialPage {
    mood,
    medications,
    workouts,

    /** Only for a record that has recordings. */
    ecg,
    ;

    val slug: String
        get() = when (this) {
            mood -> InsightsLayoutTileId.mood
            medications -> InsightsLayoutTileId.medications
            workouts -> InsightsLayoutTileId.workouts
            ecg -> InsightsLayoutTileId.ecg
        }

    /** The module the page belongs to; it goes with it. A recording of the heart is data of a device and belongs to none. */
    val moduleKey: ModuleKey?
        get() = when (this) {
            mood -> ModuleKey.mood
            workouts -> ModuleKey.workouts
            medications -> ModuleKey.medications
            ecg -> null
        }

    val title: String
        get() = localized(
            when (this) {
                mood -> "Mood"
                medications -> "Medications"
                workouts -> "Workouts"
                ecg -> "insights.ecg.title"
            },
        )

    companion object {
        fun page(forSlug: String): InsightsSpecialPage? = InsightsLayoutTileId.normalize(forSlug).let { slug -> entries.firstOrNull { it.slug == slug } }
    }
}

/** Which page of the insights belongs to a metric, both ways. */
object InsightsTabSlug {
    fun metricKind(forSlug: String): MetricKind? = InsightsLayoutTileId.kind(forSlug = forSlug)

    /** Null for a metric without a page. */
    fun slug(forKind: MetricKind): String? = InsightsLayoutTileId.slug(forKind = forKind)

    val allChartableSlugs: List<String> get() = InsightsLayoutTileId.slugToKind.keys.toList()
}
