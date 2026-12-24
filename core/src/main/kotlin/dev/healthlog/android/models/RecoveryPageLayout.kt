package dev.healthlog.android.models

/** What the page of the recovery shows: up to two lines, the rest as rows, or why there is nothing. */
data class RecoveryPageLayout(val trends: List<Reading>, val rows: List<Reading>, val empty: Empty?) {
    data class Reading(val kind: MetricKind, val latest: Double, val average30: Double) {
        val id: MetricKind
            get() = kind
    }

    enum class Empty {
        /** Nothing from a wearable at all. */
        noWearable,

        /** There are readings, but none of the last 30 days. */
        nothingRecent,
    }

    companion object {
        /** Each line takes the first of its kinds that is current. */
        val trendSlots: List<List<MetricKind>> = listOf(listOf(MetricKind.recoveryScore), listOf(MetricKind.dayStrain, MetricKind.cardioLoad))

        fun of(family: RecoveryInsightsDTO?): RecoveryPageLayout {
            val readings = family?.items.orEmpty().mapNotNull { item ->
                RecoveryInsightsDTO.familyOrder.firstOrNull { it.availabilitySummaryKey == item.id }
                    ?.let { Reading(kind = it, latest = item.latest, average30 = item.average30) }
            }
            val trends = trendSlots.mapNotNull { slot -> slot.firstNotNullOfOrNull { kind -> readings.firstOrNull { it.kind == kind } } }
            return RecoveryPageLayout(
                trends = trends,
                rows = readings.filter { reading -> trends.none { it.kind == reading.kind } },
                empty = when {
                    readings.isNotEmpty() -> null
                    // The server says whether there is anything to draw. Without an answer there is no wearable to speak of.
                    family != null && family.emptyReason == null -> Empty.nothingRecent
                    else -> Empty.noWearable
                },
            )
        }
    }
}
