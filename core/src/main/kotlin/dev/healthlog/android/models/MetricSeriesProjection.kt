package dev.healthlog.android.models

/**
 * The numbers a small chart draws, the oldest first. Of two readings at the
 * same moment the later one in the list counts.
 */
object MetricSeriesProjection {
    /** A half without its systolic value reads 0 and would press the line flat. */
    fun systolicOnly(samples: List<Measurement>): List<Double> = dedupAndSort(samples).map { it.value.primaryComponent }.filter { it > 0 }

    fun heartRate(samples: List<Measurement>): List<Double> = dedupAndSort(samples).map { it.value.primaryComponent }.filter { it > 0 }

    fun default(samples: List<Measurement>): List<Double> = dedupAndSort(samples).map { it.value.primaryComponent }

    fun project(samples: List<Measurement>, kind: MetricKind): List<Double> = when (kind) {
        MetricKind.bloodPressure -> systolicOnly(samples)
        MetricKind.pulse, MetricKind.restingHeartRate -> heartRate(samples)
        else -> default(samples)
    }

    fun dedupAndSort(samples: List<Measurement>): List<Measurement> = samples.associateBy { it.recordedAt }.values.sortedBy { it.recordedAt }
}
