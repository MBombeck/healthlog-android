package dev.healthlog.android.models.documents

/** Nobody agreed that a document goes to a model, or no longer. Swift declares it in `DocumentsRepository.swift`. */
sealed class DocumentAIConsentError : Exception() {
    data object ConsentRequired : DocumentAIConsentError() { private fun readResolve(): Any = ConsentRequired }
}
