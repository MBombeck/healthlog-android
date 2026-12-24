package dev.healthlog.android.repositories

import dev.healthlog.android.models.labs.BiomarkerCreate
import dev.healthlog.android.models.labs.BiomarkerPatch
import dev.healthlog.android.models.labs.LabResultCreate
import dev.healthlog.android.models.labs.LabResultPatch
import kotlinx.serialization.Serializable

// The labs half of `OutboxQueue+LabsIllness.swift`. Swift nests these in
// `OutboxQueue.Payloads`; Kotlin cannot from another file, so they stand in an
// object of their own.

object LabsOutboxPayloads {
    @Serializable
    data class CreateLab(val body: LabResultCreate)

    @Serializable
    data class UpdateLab(val id: String, val patch: LabResultPatch)

    @Serializable
    data class DeleteLab(val id: String)

    /** Ids that are not deleted, or somebody else's, are passed over by the server. */
    @Serializable
    data class RestoreLabs(val ids: List<String>)

    @Serializable
    data class CreateBiomarker(val body: BiomarkerCreate)

    @Serializable
    data class UpdateBiomarker(val id: String, val patch: BiomarkerPatch)

    @Serializable
    data class DeleteBiomarker(val id: String)
}

// omitted: CreateIllnessEpisode, UpdateIllnessEpisode, DeleteIllnessEpisode, RestoreIllnessEpisode, ResolveIllnessEpisode: they come with the page of illnesses
// omitted: UpsertIllnessDayLog, CreateSymptomEvent, episodeId, resolvedAt: they come with the page of illnesses
