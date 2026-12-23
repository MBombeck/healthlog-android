package dev.healthlog.android.models

/** A day, an hour or a night the server summed up. Its id names no row, so there is nothing to edit or delete. */
val Measurement.Companion.syntheticServerRowIDPrefixes: List<String>
    get() = listOf("day:", "hour:", "sleep:", "sleep-seg:")

fun Measurement.Companion.isSyntheticServerRowID(id: String): Boolean = syntheticServerRowIDPrefixes.any { id.startsWith(it) }

val Measurement.isSyntheticServerRow: Boolean
    get() = Measurement.isSyntheticServerRowID(id)
