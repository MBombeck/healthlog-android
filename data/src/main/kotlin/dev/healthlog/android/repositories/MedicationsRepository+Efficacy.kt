package dev.healthlog.android.repositories

import dev.healthlog.android.models.Glp1Plateau
import dev.healthlog.android.models.EfficacyTargetBody
import dev.healthlog.android.models.EfficacyTargetResult
import dev.healthlog.android.models.EfficacyTargetSelection
import dev.healthlog.android.models.MedicationEfficacyDTO
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.tryOrNull

/** What came of a medication, or null: a server without the route, one that refuses it and one out of reach all leave the section away. */
suspend fun MedicationsRepository.efficacy(medicationID: String): MedicationEfficacyDTO? =
    tryOrNull { api.send(APIRequest.get<MedicationEfficacyDTO>("/api/medications/$medicationID/efficacy")) }

/** Fixes what the medication is held against, or lets go of it. The page then reads [efficacy] again, which says what holds now. */
suspend fun MedicationsRepository.setEfficacyTarget(
    medicationID: String,
    selection: EfficacyTargetSelection,
    primary: Boolean? = null,
): EfficacyTargetResult = api.send(
    APIRequest.put<EfficacyTargetResult, _>(
        "/api/medications/$medicationID/efficacy/target", EfficacyTargetBody.of(selection, primary), idempotencyKey = IdempotencyKey(),
    ),
)

/** The comparison, or null when the server has none, does not know the route or could not be reached: the page then shows nothing about it. */
suspend fun MedicationsRepository.glp1Plateau(): Glp1Plateau.Answer? =
    tryOrNull { api.send(APIRequest.get<Glp1Plateau.Answer>("/api/insights/glp1-plateau")) }
