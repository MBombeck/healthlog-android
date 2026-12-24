package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.trimmingWhitespaces

/** The printed unit as it is sent beside a marker: left out when it is the marker's own. */
object LabPrintedUnit {
    fun sent(printed: String, markerUnit: String?): String? =
        printed.trimmingWhitespaces().takeIf { it.isNotEmpty() && it != markerUnit?.trimmingWhitespaces() }
}
