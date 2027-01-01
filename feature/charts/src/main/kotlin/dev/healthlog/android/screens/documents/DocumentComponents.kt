package dev.healthlog.android.screens.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.MenuContent
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.documents.DocumentConditionLink
import dev.healthlog.android.models.documents.DocumentServingClass
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.DocumentListFilter
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.util.localized
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.isActive

// MARK: - DocumentUsageBar

object DocumentUsageBar {
    /** Quiet until it matters. */
    const val nearFull = 0.8
    const val full = 0.95
}

/** How full the vault is, from four fifths on. [isFull]: nothing more fits, also when it was one large file that said so. */
@Composable
fun DocumentUsageBar(usage: DocumentUsage, isFull: Boolean = usage.remainingBytes <= 0) {
    if (!isFull && usage.usedFraction < DocumentUsageBar.nearFull) return
    val used = localizedString("documents.upload.quotaUsed", DocumentFormat.bytes(usage.usedBytes), DocumentFormat.bytes(usage.quotaBytes))
    val full = DocumentUploadSheet.message(DocumentUploadError.QuotaExceeded(quotaBytes = usage.quotaBytes, usedBytes = usage.usedBytes))
    Column(
        Modifier.padding(vertical = HLSpace.xxs).testTag("documents.usage").clearAndSetSemantics { contentDescription = if (isFull) full else used },
        Arrangement.spacedBy(HLSpace.xs),
    ) {
        if (isFull) {
            Text(full, font = HLTextRole.groupHeader.font, foregroundStyle = HLColor.statusBad)
        } else {
            HLFlowLayout(Modifier.fillMaxWidth()) {
                Text(localizedString("documents.upload.quotaAlmostFull"), font = HLTextRole.groupHeader.font, foregroundStyle = HLColor.statusWarn)
                Text(used, font = Font.hlCaption.monospacedDigit(), foregroundStyle = HLText.secondary)
            }
        }
        ProgressView(usage.usedFraction, Modifier.fillMaxWidth(), tint = if (usage.usedFraction >= DocumentUsageBar.full) HLColor.statusBad else HLColor.statusWarn)
    }
}

// MARK: - DocumentFilterMenu

/** The filter of the list: any number of kinds, one condition, one year, and the way back while one is set. */
fun MenuContent.DocumentFilterMenu(filter: DocumentListFilter, conditionChips: List<DocumentConditionLink>, years: List<Int>, apply: (DocumentListFilter) -> Unit, clear: () -> Unit) {
    Section(localized("documents.filter.kindSection")) {
        for (kind in DocumentKindMeta.order) {
            val isOn = kind in filter.kinds
            Button(DocumentKindMeta.label(kind), DocumentKindMeta.icon(kind), isSelected = isOn) { apply(filter.copy(kinds = if (isOn) filter.kinds - kind else filter.kinds + kind)) }
        }
    }
    if (conditionChips.isNotEmpty()) {
        Section(localized("documents.filter.conditionSection")) {
            Button(localized("documents.filter.allConditions"), isSelected = filter.episodeId == null) { apply(filter.copy(episodeId = null)) }
            for (chip in conditionChips) Button(chip.name, isSelected = filter.episodeId == chip.episodeId) { apply(filter.copy(episodeId = chip.episodeId)) }
        }
    }
    if (years.isNotEmpty()) {
        Section(localized("documents.filter.yearSection")) {
            Button(localized("documents.filter.allYears"), isSelected = filter.year == null) { apply(filter.copy(year = null)) }
            for (year in years) Button(year.toString(), isSelected = filter.year == year) { apply(filter.copy(year = year)) }
        }
    }
    if (filter.isActive) Section { Button(localized("documents.filter.clear"), "arrow.counterclockwise", ButtonRole.destructive, action = clear) }
}

// MARK: - DocumentRowContent

/** What the row of a document says: the title, one line, and at most one status. Everything else is on its page. */
data class DocumentRowContent(val title: String, val detail: String?, val status: Status?) {
    /** The most urgent first. */
    enum class Status {
        /** The upload is still being read. */
        processing,

        /** That ended while the list was on the screen. */
        ready,

        /** The file only opens in another app. */
        downloadOnly,
    }

    constructor(document: InboundDocument, isProcessing: Boolean, isReady: Boolean) : this(
        title = title(document),
        // The name of the file is the title where the document has none of its own.
        detail = HLRowDetail.joined(
            listOf(document.filename?.takeIf { it.isNotEmpty() && it != title(document) }, DocumentFormat.mediumDate(document.displayDate), DocumentFormat.bytes(document.byteSize)),
        ),
        status = when {
            isProcessing -> Status.processing
            isReady -> Status.ready
            document.servingClass == DocumentServingClass.attachment -> Status.downloadOnly
            else -> null
        },
    )

    val rowStatus: HLRowStatus?
        get() = when (status) {
            Status.processing -> HLRowStatus(localized("documents.card.processing"), "clock.arrow.circlepath")
            Status.ready -> HLRowStatus(localized("documents.card.ready"), "checkmark.circle", HLBadge.Tone.success)
            Status.downloadOnly -> HLRowStatus(localized("documents.card.attachmentBadge"), "arrow.down.circle")
            null -> null
        }

    /** In the order it is seen. */
    val accessibilityText: String get() = HLRowDetail.joined(listOf(title, detail, rowStatus?.title)) ?: title

    companion object {
        fun title(document: InboundDocument): String = document.resolvedTitle ?: localized("documents.card.untitled")
    }
}

// MARK: - DocumentCardRow

/**
 * A document as a row: the picture of its first page or the symbol of its kind,
 * its title and one line. While several are chosen a circle stands before it.
 */
@Composable
fun DocumentCardRow(document: InboundDocument, store: DocumentsStore, selectionMode: Boolean = false, isSelected: Boolean = false, isHighlighted: Boolean = false) {
    val isProcessing = DocumentFormat.isProcessing(document)
    // Only a row that was seen being read says that it is ready now.
    var isReady by remember(document.id) { mutableStateOf(false) }
    OnChange(isProcessing) { was, now -> if (was && !now) isReady = true }
    val said = DocumentRowContent(document, isProcessing, isReady)
    val tint = if (isHighlighted) Modifier.background(HLAccent.userBrandTint.opacity(0.12), RoundedRectangle(HLRadius.sm)) else Modifier
    HLRow(
        said.title, tint.clearAndSetSemantics { contentDescription = said.accessibilityText }, detail = said.detail, status = said.rowStatus,
        leading = {
            Row(horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap), verticalAlignment = Alignment.CenterVertically) {
                // The circle of every multiple choice, so choosing documents reads like choosing anything.
                val mark = if (selectionMode) HLChoiceRow.symbol(HLChoiceRow.Mode.multiple, isSelected) else null
                if (mark != null) HLRowGlyph(mark, tint = if (isSelected) HLText.primary else HLText.tertiary)
                DocumentRowSymbol(document, store)
            }
        },
    )
}

// omitted: isPaneSelected, rowBackground: the page beside the list of an iPad; the soft tint stands on the row itself
// inlined: isNearFull, usedLabel: DocumentUsageBar
// inlined: kindBinding, episodeBinding, yearBinding: apply with a copy of the filter
