package dev.healthlog.android.repositories

import dev.healthlog.android.models.MedicationInventoryListDTO
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest

/** What is left of a medication. An actor in Swift, without state here. */
class MedicationTherapyLogRepository(private val api: APIClientProtocol) {
    suspend fun inventoryList(medicationID: String): MedicationInventoryListDTO =
        api.send(APIRequest.get<MedicationInventoryListDTO>("/api/medications/$medicationID/inventory"))
}
