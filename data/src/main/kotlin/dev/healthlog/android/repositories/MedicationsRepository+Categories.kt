package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.IdempotencyKey
import kotlinx.serialization.Serializable

/** One of the person's own categories of medications. */
@Serializable
data class MedicationCustomCategory(
    /** `custom:<uuid>`, what the `category` of a medication carries. */
    val key: String,
    /** The person's own words. */
    val label: String,
    /** False: hidden from the choice, still shown on its medications. */
    val isActive: Boolean = true,
) {
    val id: String
        get() = key
}

// `GET` lists the record's own categories in the order of the web's choice, the
// hidden ones too; `POST { label }` adds one and answers with its key. Nothing
// waits in the queue, because a medication can only name a key the server has
// already given out.

/** The server takes at most this many characters. */
val MedicationsRepository.Companion.categoryLabelLimit: Int
    get() = 40

/** The code of a 21st category. */
val MedicationsRepository.Companion.categoryLimitReachedCode: String
    get() = "medications.category.limitReached"

@Serializable
private data class CategoryList(val categories: List<MedicationCustomCategory>)

@Serializable
private data class NewCategory(val label: String)

suspend fun MedicationsRepository.customCategories(): List<MedicationCustomCategory> =
    api.send(APIRequest.get<CategoryList>("/api/medications/categories")).categories

suspend fun MedicationsRepository.createCategory(label: String): MedicationCustomCategory =
    api.send(APIRequest.post<MedicationCustomCategory, _>("/api/medications/categories", NewCategory(label), idempotencyKey = IdempotencyKey()))
