@file:JvmName("LabMarkerSearch")

package dev.healthlog.android.screens.labs

import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.selectable
import dev.healthlog.android.services.vision.LabSpecimen
import dev.healthlog.android.util.trimmingWhitespaces

/** The markers a person can choose by hand, found by name, other spelling or panel. */
fun Collection<BiomarkerDTO>.matching(query: String): List<BiomarkerDTO> {
    val needle = LabSpecimen.fold(query.trimmingWhitespaces())
    if (needle.isEmpty()) return selectable
    return selectable.filter { marker ->
        (listOf(marker.name) + marker.aliases + listOfNotNull(LabPanelName.display(marker.panel))).any { needle in LabSpecimen.fold(it) }
    }
}
