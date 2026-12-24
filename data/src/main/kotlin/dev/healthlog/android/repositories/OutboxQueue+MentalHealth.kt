package dev.healthlog.android.repositories

import dev.healthlog.android.models.mentalhealth.CreateAssessmentRequest
import kotlinx.serialization.Serializable

/** `createMentalHealthAssessment`: the answers wait sealed, like every payload, and go with the row. */
@Serializable
data class CreateMentalHealthAssessment(val body: CreateAssessmentRequest)
