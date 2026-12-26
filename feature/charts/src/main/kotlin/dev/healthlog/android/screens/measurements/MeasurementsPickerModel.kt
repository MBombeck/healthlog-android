package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.insights.InsightsCategoryGroups
import dev.healthlog.android.screens.insights.InsightsMetricCategory

/** Which kinds the list of the metrics shows, in which section and in which order. Only kinds with data. */
object MeasurementsPickerModel {
    /** [category] is null for the metrics that stand by themselves; they come first. */
    data class Section(val id: String, val category: InsightsMetricCategory?, val kinds: List<MetricKind>)

    fun sections(kindsWithData: Set<MetricKind>): List<Section> {
        val byCategory = kindsWithData.sorted().groupBy { InsightsCategoryGroups.category(`for` = it) }
        return listOfNotNull(byCategory[null]?.let { Section("core", null, it) }) +
            InsightsMetricCategory.entries.mapNotNull { category -> byCategory[category]?.let { Section(category.rawValue, category, it) } }
    }

    /** Every kind that is listed, as it is listed. */
    fun orderedKinds(kindsWithData: Set<MetricKind>): List<MetricKind> = sections(kindsWithData).flatMap { it.kinds }

    // inlined: canonicalOrder: the order of the entries is the natural one of an enum here
    // inlined: sorted: the natural order
}
