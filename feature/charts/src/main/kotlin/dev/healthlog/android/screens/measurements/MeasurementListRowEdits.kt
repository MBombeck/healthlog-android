package dev.healthlog.android.screens.measurements

import dev.healthlog.android.models.Measurement

/**
 * The two lists of "All measurements": the page itself and, under a chosen
 * source, the page the server filtered, which is shown in its place. An edit
 * or a deletion has to reach both, or the chosen source keeps the old row.
 */
internal data class MeasurementListRows(val measurements: List<Measurement>, val sourceFiltered: List<Measurement>?) {
    fun apply(edit: Measurement): MeasurementListRows = MeasurementListRows(replacing(edit, measurements), sourceFiltered?.let { replacing(edit, it) })

    fun remove(ids: Set<String>): MeasurementListRows = MeasurementListRows(measurements.filter { it.id !in ids }, sourceFiltered?.filter { it.id !in ids })

    private fun replacing(edit: Measurement, rows: List<Measurement>) = rows.map { if (it.id == edit.id) edit else it }
}
