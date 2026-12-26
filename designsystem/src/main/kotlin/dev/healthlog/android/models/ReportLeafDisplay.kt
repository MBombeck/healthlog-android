package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty

/**
 * The name of one part of a report. The list of the parts comes from the
 * server. Its name is the app's own, else the server's, else its id as words, so
 * a part nobody named is still seen by whoever shares it.
 */
object ReportLeafDisplay {
    /** [labels] are the server's names, `ServerCapabilities.Share.labels`. */
    fun label(`for`: String, labels: Map<String, String> = emptyMap()): String = ownName(`for`) ?: labels[`for`]?.ifBlank { null } ?: humanized(`for`)

    private fun ownName(leaf: String): String? = when (leaf) {
        // The two pressures are parts of their own; the metric names both alike.
        "BLOOD_PRESSURE_SYS" -> localized("timeline.values.bloodPressureSys")
        "BLOOD_PRESSURE_DIA" -> localized("timeline.values.bloodPressureDia")
        else -> ServerMeasurementType.entries.fromRawValue(leaf)?.metricKind?.takeIf { it != MetricKind.unknown }?.displayName ?: catalogued(leaf)
    }

    /** A key without a text comes back as it is. */
    private fun catalogued(leaf: String): String? {
        val key = "report.leaf.$leaf"
        return localized(key).takeIf { it != key && it.isNotEmpty() }
    }

    /** `MEDICATION_ADMINISTRATIONS` becomes "Medication administrations": readable, and never wrong. */
    fun humanized(leaf: String): String = leaf.splitOmittingEmpty('_').joinToString(" ") { it.lowercase() }.replaceFirstChar { it.uppercase() }
        .ifEmpty { leaf }
}
