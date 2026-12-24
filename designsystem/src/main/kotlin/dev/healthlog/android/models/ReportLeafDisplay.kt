package dev.healthlog.android.models

import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty

/** The name of one part of a report. The list of the parts comes from the server, this only words it. */
object ReportLeafDisplay {
    fun label(`for`: String): String {
        ServerMeasurementType.entries.fromRawValue(`for`)?.metricKind?.let { return it.displayName }
        val key = "report.leaf.$`for`"
        val resolved = localized(key)
        // A key without a text comes back as it is.
        return if (resolved == key) humanized(`for`) else resolved
    }

    /** `MEDICATION_ADMINISTRATIONS` becomes "Medication administrations": readable, and never wrong. */
    fun humanized(leaf: String): String = leaf.splitOmittingEmpty('_').joinToString(" ") { it.lowercase() }.replaceFirstChar { it.uppercase() }
        .ifEmpty { leaf }
}
