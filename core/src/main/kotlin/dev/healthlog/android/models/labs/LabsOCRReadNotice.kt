package dev.healthlog.android.models.labs

import dev.healthlog.android.models.documents.DocumentAIConsentError
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale

/** One line above the review for each limit a read met. None keeps anyone from saving. */
sealed interface LabsOCRLimitLine {
    /** The reader stopped at its limit. Without [pages] the report went as one read. */
    data class Truncated(val pages: List<Int>) : LabsOCRLimitLine
    data class UnreadPages(val pages: List<Int>) : LabsOCRLimitLine
    data class Stopped(val stop: LabsOCRStop) : LabsOCRLimitLine

    /** Only the first pages of a long PDF. */
    data class PageCoverage(val read: Int, val total: Int) : LabsOCRLimitLine

    /** More readings than one scan carries. */
    data class RowsCapped(val kept: Int, val found: Int) : LabsOCRLimitLine

    val message: String
        get() = when (this) {
            is Truncated -> when (pages.size) {
                0 -> localized("labs.ocr.limit.truncated")
                1 -> localized("labs.ocr.limit.truncatedPage.%@", list(pages))
                else -> localized("labs.ocr.limit.truncatedPages.%@", list(pages))
            }
            is UnreadPages ->
                if (pages.size == 1) localized("labs.ocr.limit.unreadPage.%@", list(pages)) else localized("labs.ocr.limit.unreadPages.%@", list(pages))
            is Stopped -> when (stop) {
                LabsOCRStop.budget -> localized("labs.ocr.limit.stoppedBudget")
                LabsOCRStop.unavailable -> localized("labs.ocr.limit.stoppedUnavailable")
                LabsOCRStop.error -> localized("labs.ocr.limit.stoppedError")
            }
            is PageCoverage -> localized("labs.ocr.limit.pageCoverage.%lld.%lld", read, total)
            is RowsCapped -> localized("labs.ocr.limit.rowsCapped.%lld.%lld", found, kept)
        }

    companion object {
        /** First what was not read, then why, then what the list leaves out. */
        fun lines(`for`: LabsOCRExtractResult): List<LabsOCRLimitLine> = buildList {
            `for`.pageCoverage?.takeIf { it.read < it.total }?.let { add(PageCoverage(it.read, it.total)) }
            `for`.truncatedPages?.let { add(Truncated(it)) }
            if (`for`.unreadPages.isNotEmpty()) add(UnreadPages(`for`.unreadPages))
            `for`.stoppedBy?.let { add(Stopped(it)) }
            `for`.rowsCapped?.takeIf { it.kept < it.found }?.let { add(RowsCapped(it.kept, it.found)) }
        }

        private fun list(pages: List<Int>): String = LocaleFormats.current.list(pages.sorted().map { "$it" }, Locale.getDefault())
    }
}

/** Why a read ended without rows. Each has a sentence of its own. */
enum class LabsOCRFailure {
    tooLarge,
    outputLimit,

    /** Nothing is left of the day's budget. */
    budgetExceeded,

    /** Too many reads in a short time. */
    rateLimited,
    readerBusy,
    fileType,

    /** The run outlived its wait. */
    timedOut,
    consentRequired,

    /** Switched off, or not permitted for this record. */
    unavailable,
    offline,

    /** The app was away too long for the upload. */
    backgroundEnded,
    failed,
    ;

    val messageKey: String
        get() = when (this) {
            tooLarge -> "labs.ocr.error.tooLarge"
            outputLimit -> "documents.read.outputLimit"
            budgetExceeded -> "labs.ocr.error.budgetExceeded"
            rateLimited -> "labs.ocr.error.rateLimited"
            readerBusy -> "documents.read.readerBusy"
            fileType -> "labs.ocr.error.fileType"
            timedOut -> "labs.ocr.error.timedOut"
            consentRequired -> "labs.ocr.error.consentRequired"
            unavailable -> "labs.ocr.error.unavailable"
            offline -> "labs.ocr.error.offline"
            backgroundEnded -> "labs.ocr.error.backgroundEnded"
            failed -> "labs.ocr.error.failed"
        }

    companion object {
        fun of(error: Throwable): LabsOCRFailure = when (error) {
            is DocumentAIConsentError -> consentRequired
            is LabUploadInterrupted -> backgroundEnded
            is HLError.RateLimited -> rateLimited
            is HLError.Offline, is HLError.Network -> offline
            is HLError.AiUnavailable, is HLError.ModuleDisabled -> unavailable
            is HLError.Server -> from(status = error.status, code = error.code.orEmpty())
            else -> failed
        }

        private val byCode: Map<String, LabsOCRFailure> = mapOf(
            "labs.ocr.fileTooLarge" to tooLarge,
            "labs.ocr.tooLarge" to tooLarge,
            "labs.ocr.outputLimit" to outputLimit,
            "labs.ocr.budgetExceeded" to budgetExceeded,
            "labs.ocr.rateLimited" to rateLimited,
            "aiRuns.readerBusy" to readerBusy,
            "labs.ocr.fileType" to fileType,
            "aiRuns.timedOut" to timedOut,
            "aiRuns.workerUnavailable" to timedOut,
            "consent.ai.required" to consentRequired,
            "module.disabled" to unavailable,
            "ai.record.notPermitted" to unavailable,
            "ai.unavailable" to unavailable,
            "labs.ocr.providerUnsupported" to unavailable,
        )

        private fun from(status: Int, code: String): LabsOCRFailure {
            byCode[code]?.let { return it }
            if (code.startsWith("assistant.disabled")) return unavailable
            return when (status) {
                413 -> tooLarge
                415 -> fileType
                else -> failed
            }
        }
    }
}
