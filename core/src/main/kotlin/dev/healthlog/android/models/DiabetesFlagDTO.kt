package dev.healthlog.android.models

import kotlinx.serialization.Serializable

/** `/api/auth/me/diabetes`, both ways. */
@Serializable
data class DiabetesFlagDTO(val hasDiabetes: Boolean)
