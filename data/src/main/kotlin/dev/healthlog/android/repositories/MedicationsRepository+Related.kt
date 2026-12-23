package dev.healthlog.android.repositories

import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationWireDTO
import dev.healthlog.android.models.toDomain
import dev.healthlog.android.services.APIRequest

/** One medication with everything related to it, which the list leaves out. */
suspend fun MedicationsRepository.medication(id: String): Medication =
    api.send(APIRequest.get<MedicationWireDTO>("/api/medications/$id")).toDomain()
