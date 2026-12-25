package dev.healthlog.android.stores

import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.models.labs.LabResultPatch
import dev.healthlog.android.models.records.over
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.makeProvisionalEntityID
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.iso8601

// Rows for what waits in the outbox. Their id is the app's, and nothing judges
// the value: only the server does. The next load puts the real ones in their place.

/** Made before the write and sent along with the waiting row: that is how a later change of the record finds the real one. */
internal fun optimisticID(): String = OutboxQueue.makeProvisionalEntityID()

internal fun LabsStore.optimisticLab(from: LabResultCreate, id: String): LabResultDTO {
    val now = iso8601(HLClock.now())
    return LabResultDTO(
        id = id,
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

internal fun LabsStore.optimisticBiomarker(from: BiomarkerCreate, id: String): BiomarkerDTO {
    val now = iso8601(HLClock.now())
    return BiomarkerDTO(
        id = id,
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

/** A reading as it will be once the patch has arrived. How it is judged says the server then. */
internal fun LabResultDTO.applying(patch: LabResultPatch): LabResultDTO = copy(
    panel = patch.panel.over(panel),
    analyte = patch.analyte ?: analyte,
    value = if (patch.valueText != null) null else patch.value ?: value,
    valueText = if (patch.value != null) null else patch.valueText ?: valueText,
    unit = patch.unit ?: unit,
    referenceLow = patch.referenceLow.over(referenceLow),
    referenceHigh = patch.referenceHigh.over(referenceHigh),
    takenAt = patch.takenAt ?: takenAt,
    rangeStatus = LabRangeStatus.unknown,
)
