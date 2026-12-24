package dev.healthlog.android.stores

import dev.healthlog.android.models.documents.DocumentAiTextRequest
import dev.healthlog.android.models.documents.DocumentIndexResult
import dev.healthlog.android.models.documents.DocumentReindexResult
import dev.healthlog.android.models.documents.DocumentSuggestion
import dev.healthlog.android.models.documents.DocumentSummary
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.repositories.index
import dev.healthlog.android.repositories.reindexAll
import dev.healthlog.android.repositories.suggest
import dev.healthlog.android.repositories.summary

// What a model does with a document. The page keeps the answers, not the store:
// they are gone when it closes. Everything throws, so the page can say why.

/** The server's half of the answer. The page also asks whether the person agreed. */
val DocumentsStore.assistAvailable: Boolean
    get() = usage?.assistAvailable ?: false

val DocumentsStore.contentIndexEnabled: Boolean
    get() = usage?.contentIndex?.enabled ?: false

/** Writes nothing. */
suspend fun DocumentsStore.suggest(id: String, text: DocumentAiTextRequest? = null): DocumentSuggestion =
    underLease { repository.suggest(id = id, text = text) }

suspend fun DocumentsStore.summarise(
    id: String,
    mode: DocumentSummaryMode = DocumentSummaryMode.summary,
    text: DocumentAiTextRequest? = null,
): DocumentSummary = underLease { repository.summary(id = id, mode = mode, text = text) }

suspend fun DocumentsStore.indexContent(id: String, text: DocumentAiTextRequest? = null): DocumentIndexResult = underLease { lease ->
    val result = repository.index(id = id, text = text)
    lease.requireCurrent()
    refreshUsage()
    result
}

suspend fun DocumentsStore.reindexAll(): DocumentReindexResult = underLease { lease ->
    val result = repository.reindexAll()
    lease.requireCurrent()
    refreshUsage()
    result
}
