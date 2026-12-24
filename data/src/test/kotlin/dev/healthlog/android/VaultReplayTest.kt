package dev.healthlog.android

import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.models.documents.DocumentAiTextRequest
import dev.healthlog.android.models.documents.DocumentChatError
import dev.healthlog.android.models.documents.DocumentChatStreamToken
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentSummaryMode
import dev.healthlog.android.models.documents.DocumentTextExtractRequest
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadDuplicate
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.labs.LabsOCRCommitRequest
import dev.healthlog.android.repositories.DocumentAIConsentLease
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.LabsOCRRepository
import dev.healthlog.android.repositories.chatHistory
import dev.healthlog.android.repositories.chatStream
import dev.healthlog.android.repositories.index
import dev.healthlog.android.repositories.isOutputLimit
import dev.healthlog.android.repositories.isReaderBusy
import dev.healthlog.android.repositories.readLabValues
import dev.healthlog.android.repositories.reindexAll
import dev.healthlog.android.repositories.suggest
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** `tools/requests/Sources/requests/Vault.swift` in Kotlin, see [ReplayTest]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultReplayTest : ReplayTest() {
    private val agreed = DocumentAIConsentLeaseProvider {
        DocumentAIConsentLease(ownerUserID = "hermetic-user", bearerToken = "lease-1", scope = DocumentAIConsentLease.Scope.ServerManaged)
    }
    private val pdf = "%PDF-1.4".encodeUtf8()

    /** The errors of these areas, in words both sides can say. */
    private fun told(error: Exception): String {
        if (DocumentsRepository.isModuleDisabled(error)) return "module disabled"
        DocumentsRepository.aiRefusalKind(error)?.let { return "refused $it" }
        return when (error) {
            is DocumentUploadDuplicate -> "duplicate of ${error.existingId}"
            is DocumentUploadError.FileTooLarge -> "too large, ${error.maxFileBytes} at most"
            is DocumentUploadError.QuotaExceeded -> "no room, ${error.usedBytes} of ${error.quotaBytes}"
            is DocumentUploadError.UnsupportedType -> "unsupported type"
            is DocumentUploadError.RateLimited, is HLError.RateLimited -> "rate limited"
            is DocumentUploadError.Generic -> "generic ${error.detail}"
            is DocumentAIConsentError.ConsentRequired, is DocumentChatError.ConsentRequired -> "consent required"
            is DocumentChatError.NotIndexed -> "not indexed"
            is DocumentChatError.OperatorDisabled -> "switched off"
            is DocumentChatError.LimitReached -> "limit reached"
            is DocumentChatError.EmptyReply -> "empty reply"
            is DocumentChatError.Decode -> "no frames"
            is DocumentChatError.Provider -> "provider ${error.code}"
            is HLError.Server -> "server ${error.status} ${error.code ?: "-"}"
            else -> "something else"
        }
    }

    private suspend fun attempt(refused: (Exception) -> Unit = { say(told(it)) }, body: suspend () -> Unit) {
        try {
            body()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            refused(error)
        }
    }

    @Test
    fun uploads() = flow("body.uploads") { w, _ ->
        val repo = DocumentsRepository(w.api)
        val plain = DocumentUploadDraft(pdf, filename = "scan.pdf", mimeType = "application/pdf")
        val described = DocumentUploadDraft(
            pdf, filename = "Befund März.pdf", mimeType = "application/pdf", title = "Blood count", kind = DocumentKind.labResult,
            documentDate = "2026-12-01", episodeIds = listOf("ep-1", "ep-2"), defersAIRead = true,
        )
        val empty = DocumentUploadDraft(pdf, filename = "scan.pdf", mimeType = "application/pdf", title = "", documentDate = "")
        for (draft in listOf(plain, described, empty) + List(8) { plain }) {
            attempt {
                val outcome = repo.upload(draft, usage = null)
                say(outcome.document.id, outcome.isDuplicate)
            }
        }
        // Neither of the two leaves the device.
        repeat(2) { attempt { repo.upload(plain, usage = repo.usage()) } }
        val (file, response) = repo.original("doc-1")
        say(file.decodeToString(), response.statusCode)
    }

    @Test
    fun `what a model reads in the background`() = flow("body.reads") { w, _ ->
        val repo = DocumentsRepository(w.api, externalAIConsent = agreed)
        for (text in listOf(null, DocumentTextExtractRequest(text = "Ferritin 21,5", kind = DocumentKind.labResult))) {
            val read = repo.extract("doc-1", text = text)
            say(read.document.id, read.facts.size, read.extractionIncomplete)
        }
        attempt({ say(told(it), DocumentsRepository.isReaderBusy(it)) }) { repo.index("doc-1") }
        val index = repo.index("doc-1", text = DocumentAiTextRequest(text = "Ferritin 21,5"))
        say(index.documentId, index.indexed, index.tokenCount)
        say(repo.summary("doc-1", mode = DocumentSummaryMode.text, preferRun = true).prose ?: "-")
        attempt({ say(told(it), DocumentsRepository.isOutputLimit(it)) }) { repo.summary("doc-1", preferRun = true) }
        attempt { repo.summary("doc-1", text = DocumentAiTextRequest(text = "Ferritin 21,5", kind = DocumentKind.labResult), preferRun = true) }
        repeat(5) {
            attempt {
                val suggestion = repo.suggest("doc-1", preferRun = true)
                say(suggestion.title ?: "-", suggestion.kind?.rawValue ?: "-", suggestion.hasAny)
            }
        }
        say(repo.reindexAll().enqueued)
        say(repo.readLabValues("doc-1").facts.size)
        // Nobody agreed: nothing is sent.
        attempt { DocumentsRepository(w.api).extract("doc-1") }
    }

    @Test
    fun `the conversation about a document`() = flow("body.chat") { w, _ ->
        val repo = DocumentsRepository(w.api, externalAIConsent = agreed)
        for (message in repo.chatHistory("doc-1", conversationId = "chat-1").detail?.messages.orEmpty()) {
            say(message.id, message.role.rawValue, message.content)
        }
        repeat(8) { turn ->
            var heard = ""
            var done = "-"
            attempt({ say(heard, done, told(it)) }) {
                repo.chatStream("doc-1", message = "What about iron?", conversationId = "chat-1".takeIf { turn > 0 }, locale = "en").collect { token ->
                    when (token) {
                        is DocumentChatStreamToken.Token -> heard += "[${token.text}]"
                        is DocumentChatStreamToken.Done -> done = "${token.conversationId ?: "-"} ${token.messageId ?: "-"}"
                    }
                }
                say(heard, done)
            }
        }
    }

    @Test
    fun `the report of a laboratory`() = flow("body.reports") { w, _ ->
        val repo = LabsOCRRepository(w.api, consent = agreed)
        val capability = repo.capability()
        say(capability?.mode?.rawValue ?: "-", capability?.offersServerRead ?: false, capability?.pdfSupported ?: false)
        val read = repo.extract(LabsOCRRepository.Upload.Text("Ferritin 21,5 µg/L"))
        for (row in read.rows) {
            say(
                row.analyte, row.value ?: -1.0, row.valueText ?: "-", row.unit ?: "-", row.referenceLow ?: -1.0, row.takenAt ?: "-",
                row.confidence?.isWeak ?: false, row.duplicateOf ?: "-",
            )
        }
        say(
            read.reportDate ?: "-", read.truncatedPages.orEmpty(), read.unreadPages, read.stoppedBy?.rawValue ?: "-", read.pageCoverage?.read ?: -1,
            read.rowsCapped?.found ?: -1,
        )
        val picture = repo.extract(LabsOCRRepository.Upload.Jpeg("JPEG".encodeUtf8())) { say("status", it.rawValue) }
        say(picture.rows.firstOrNull()?.analyte ?: "-", picture.stoppedBy?.rawValue ?: "-")
        repeat(2) { attempt { repo.extract(LabsOCRRepository.Upload.Pdf(pdf)) } }
        attempt { repo.extract(LabsOCRRepository.Upload.Jpeg(ByteArray(LabsOCRRepository.maxUploadBytes + 1).toByteString())) }
        attempt { LabsOCRRepository(w.api, consent = DocumentAIConsentLeaseProvider.denied).extract(LabsOCRRepository.Upload.Text("Ferritin")) }
        val row = LabsOCRCommitRequest.Row(
            analyte = "Ferritin", value = 21.5, valueText = null, unit = "µg/L", referenceLow = 30.0, referenceHigh = null, referenceText = null,
            takenAt = "2026-12-01", biomarkerId = "bio-1",
        )
        val result = repo.commit(LabsOCRCommitRequest(rows = listOf(row)), idempotencyKey = IdempotencyKey(raw = fixedKey))
        say(result.insertedCount, result.skipped.joinToString(",") { "${it.analyte}:${it.reason}" })
    }
}
