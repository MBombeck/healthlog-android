package dev.healthlog.android.repositories

import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.models.records.AllergyPatch
import dev.healthlog.android.models.records.FamilyHistoryCreate
import dev.healthlog.android.models.records.FamilyHistoryPatch
import kotlinx.serialization.Serializable

/** What a waiting row about an allergy or the family history holds. Swift nests them in `OutboxQueue.Payloads`. */
object RecordsPayloads {
    @Serializable
    data class CreateAllergy(val body: AllergyCreate)

    @Serializable
    data class UpdateAllergy(val id: String, val patch: AllergyPatch)

    @Serializable
    data class DeleteAllergy(val id: String)

    @Serializable
    data class CreateFamilyHistory(val body: FamilyHistoryCreate)

    @Serializable
    data class UpdateFamilyHistory(val id: String, val patch: FamilyHistoryPatch)

    @Serializable
    data class DeleteFamilyHistory(val id: String)
}
