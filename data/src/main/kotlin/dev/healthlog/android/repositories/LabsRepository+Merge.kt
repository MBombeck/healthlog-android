package dev.healthlog.android.repositories

import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.models.labs.BiomarkerMergeRequest
import dev.healthlog.android.models.labs.BiomarkerMergeResult
import dev.healthlog.android.models.labs.LabResultDTO
import dev.healthlog.android.services.APIRequest

/**
 * A real merge moves the readings and deletes the sources, and nothing takes it
 * back. So it never waits in the outbox: nobody would be there to see it land.
 */
suspend fun LabsRepository.mergeBiomarkers(into: String, sourceIds: List<String>, dryRun: Boolean): BiomarkerMergeResult {
    val result = api.send(APIRequest.post<BiomarkerMergeResult, _>("/api/biomarkers/$into/merge", BiomarkerMergeRequest(sourceIds, dryRun)))
    if (!dryRun) invalidate(listOf(CacheKey.Biomarkers, CacheKey.LabsResults))
    return result
}

/** Everything of one marker, for a page whose readings lie beyond the first page of the list. */
suspend fun LabsRepository.markerHistory(biomarkerId: String?, analyte: String?): List<LabResultDTO> =
    labs(biomarkerId = biomarkerId, analyte = if (biomarkerId == null) analyte else null, limit = 500).results
