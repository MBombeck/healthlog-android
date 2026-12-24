package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601
import java.util.Locale
import java.util.UUID

// Rows for what waits in the outbox. Their id is the app's, and nothing judges
// the value: only the server does. The next load puts the real ones in their place.

private fun optimisticID(): String = "optimistic-${UUID.randomUUID().toString().uppercase(Locale.ROOT)}"

internal fun LabsStore.optimisticLab(from: LabResultCreate): LabResultDTO {
    val now = iso8601(HLClock.now())
    return LabResultDTO(
        id = optimisticID(),
        biomarkerId = from.biomarkerId,
        panel = from.panel,
        analyte = from.analyte.orEmpty(),
        value = from.value,
        valueText = from.valueText,
        unit = from.unit.orEmpty(),
        referenceLow = from.referenceLow,
        referenceHigh = from.referenceHigh,
        takenAt = from.takenAt,
        source = from.source ?: "MANUAL",
        hasNote = !from.note.isNullOrEmpty(),
        rangeStatus = LabRangeStatus.unknown,
        createdAt = now,
        updatedAt = now,
    )
}

internal fun LabsStore.optimisticBiomarker(from: BiomarkerCreate): BiomarkerDTO {
    val now = iso8601(HLClock.now())
    return BiomarkerDTO(
        id = optimisticID(),
        name = from.name,
        unit = from.unit,
        lowerBound = from.lowerBound,
        upperBound = from.upperBound,
        panel = from.panel,
        hasContext = !from.context.isNullOrEmpty(),
        context = from.context,
        createdAt = now,
        updatedAt = now,
    )
}
