package dev.healthlog.android.repositories

import dev.healthlog.android.models.SymptomEventCreate
import dev.healthlog.android.models.illness.IllnessDayLogUpsert
import dev.healthlog.android.models.illness.IllnessEpisodeCreate
import dev.healthlog.android.models.illness.IllnessEpisodePatch
import kotlinx.serialization.Serializable

// The illness half of `OutboxQueue+LabsIllness.swift`. Swift nests these in
// `OutboxQueue.Payloads`; Kotlin cannot from another file.

object IllnessOutboxPayloads {
    @Serializable
    data class CreateIllnessEpisode(val body: IllnessEpisodeCreate)

    @Serializable
    data class UpdateIllnessEpisode(val id: String, val patch: IllnessEpisodePatch)

    @Serializable
    data class DeleteIllnessEpisode(val id: String)

    @Serializable
    data class RestoreIllnessEpisode(val id: String)

    @Serializable
    data class ResolveIllnessEpisode(val id: String, val resolvedAt: String? = null)

    @Serializable
    data class UpsertIllnessDayLog(val episodeId: String, val body: IllnessDayLogUpsert)

    @Serializable
    data class CreateSymptomEvent(val body: SymptomEventCreate)
}
// omitted: CreateLab, UpdateLab, DeleteLab, RestoreLabs, CreateBiomarker, UpdateBiomarker, DeleteBiomarker, ids: the labs half comes with its area
