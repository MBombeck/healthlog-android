package dev.healthlog.android.models

import dev.healthlog.android.util.localized

/** Which of the two heart rates the tile of the pulse carries. The server decides, the app names it. */
object PulseMeasureRule {
    val order: List<MetricKind> = listOf(MetricKind.restingHeartRate, MetricKind.pulse)

    internal val restingTitle: String
        get() = localized("Resting heart rate")

    fun kind(forWire: String): MetricKind? = order.firstOrNull { it.availabilitySummaryKey == forWire }

    fun shownKind(of: DashboardMetric): MetricKind = if (of.kind == MetricKind.pulse) of.pulseMeasure ?: MetricKind.pulse else of.kind

    /** A tile with the resting heart rate becomes one of its own: its name, its page, its place. */
    fun tile(`for`: DashboardMetric): DashboardMetric {
        val kind = shownKind(of = `for`)
        if (kind == `for`.kind) return `for`
        return `for`.copy(kind = kind, title = restingTitle, titleKey = null)
    }
}
