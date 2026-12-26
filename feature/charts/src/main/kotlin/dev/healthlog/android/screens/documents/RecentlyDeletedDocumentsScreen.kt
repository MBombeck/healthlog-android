package dev.healthlog.android.screens.documents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.documents.DeletedDocument
import dev.healthlog.android.models.documents.DocumentUsage
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.DocumentsTrashStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.flow.first

/** The page under the link of the vault. */
data object RecentlyDeletedDocumentsRoute

/**
 * The deleted documents the server has not removed for good yet, the last one
 * first. "Restore" and "Delete now" stand on the swipe and in the menu of a row.
 */
@Composable
fun RecentlyDeletedDocumentsScreen(vault: DocumentsStore, onBack: () -> Unit) {
    val model = rememberPageStore("trash") { DocumentsTrashStore(vault) }
    LaunchedEffect(model) { model.load() }
    HLNavigationPage(onBack, title = localizedString("documents.trash.title")) {
        when (model.phase) {
            DocumentsTrashStore.Phase.moduleOff -> Refusal(reason = null)
            DocumentsTrashStore.Phase.notOffered -> Refusal(localizedString("documents.trash.notOffered"))
            else -> HLAsyncListScreen(
                model.listPhase, refresh = { model.load() }, loading = { HLAsyncListSkeletonRows(rowCount = 3) },
                empty = { HlStateFreeArea { HLEmptyState("trash", localizedString("documents.trash.emptyTitle")) } },
            ) { model.LoadedRows() }
        }
    }
}

private val DocumentsTrashStore.listPhase: HLLoadPhase
    get() = when {
        rows.isNotEmpty() -> HLLoadPhase.Loaded
        phase == DocumentsTrashStore.Phase.loading -> HLLoadPhase.Loading
        phase == DocumentsTrashStore.Phase.failed -> HLLoadPhase.Error { load() }
        else -> HLLoadPhase.Empty
    }

@Composable
private fun Refusal(reason: String?) = HLPage { FeatureDisabledCard(variant = FeatureDisabledCard.Variant.hero, reason = reason) }

@Composable
private fun DocumentsTrashStore.LoadedRows() {
    outcome?.let { Section { DocumentOutcomeBanner(it, "documents.trash.outcome", ::acknowledgeOutcome) } }
    Section(
        footer = {
            graceDays?.takeIf { it > 0 }?.let { Text(localizedString("documents.trash.subtitle", it)) }
            cap?.limit?.takeIf { isTruncated }?.let { Text(localizedString("documents.trash.truncated", it), Modifier.testTag("documents.trash.truncated")) }
        },
    ) { for (row in rows) key(row.id) { DeletedDocumentRow(row, this@LoadedRows) } }
}

/** What it is, when it was deleted and when it goes for good. */
@Composable
private fun DeletedDocumentRow(row: DeletedDocument, model: DocumentsTrashStore) {
    val isBusy = row.id in model.busyIDs
    val restoreTitle = localizedString("documents.trash.restore")
    val restore = { if (!isBusy) Task { model.restore(row) } }
    val purge = HLDeleteAction.confirmed(localizedString("documents.trash.purgeConfirmTitle"), localizedString("documents.trash.purgeConfirmBody"), localizedString("documents.trash.purgeConfirm")) {
        if (!isBusy) model.purge(row)
    }
    HlDeleteConfirmation {
        val entry = rememberDeleteMenuEntry(purge)
        HlSwipeDelete(purge, listOf(HLSwipeAction(restoreTitle, "arrow.uturn.backward", HLAccent.userBrandTint) { restore() })) { swipe ->
            ContextMenu(
                {
                    Button(restoreTitle, "arrow.uturn.backward", enabled = !isBusy, identifier = "documents.trash.restore.${row.id}") { restore() }
                    HLDeleteMenuItem(entry)
                },
            ) {
                HLRow(
                    row.resolvedTitle ?: localizedString("documents.card.untitled"),
                    swipe.testTag("documents.trash.row.${row.id}").alpha(if (isBusy) 0.5f else 1f).semantics(mergeDescendants = true) {},
                    detail = HLRowDetail.joined(DeletedDocumentRowDates.lines(row)),
                    leading = { HLRowGlyph(DocumentKindMeta.icon(row.kind)) },
                )
            }
        }
    }
}

/** "Deleted on 4 Nov, removed on 4 Dec": each part only when the server sent its date. The year stands only outside this one. */
object DeletedDocumentRowDates {
    fun lines(row: DeletedDocument, now: Instant = HLClock.now()): List<String> = buildList {
        row.deletedAt?.let(DocumentFormat::instant)?.let { add(localized("documents.trash.deletedOn.part", HLDateFormat.dayMonth(it, relativeTo = now))) }
        row.purgeAt?.let(DocumentFormat::instant)?.let {
            val part = localized("documents.trash.removesOn.part", HLDateFormat.dayMonth(it, relativeTo = now))
            // Alone, the second part starts the line.
            add(if (isEmpty()) part.replaceFirstChar { first -> first.titlecase(Locale.getDefault()) } else part)
        }
    }
}

object RecentlyDeletedDocumentsLink {
    /** Never for an older server, and never in the record of somebody else: there the count is 0. */
    fun isOffered(usage: DocumentUsage?): Boolean = (usage?.deletedCount ?: 0) > 0
}

/** The quiet link under the list. */
@Composable
fun RecentlyDeletedDocumentsLink(count: Int, open: () -> Unit) =
    HLLinkButton(localizedString("documents.trash.entryLabel", count), Modifier.testTag("documents.trash.link"), systemImage = "trash", action = open)

// inlined: outcomeBanner: DocumentOutcomeBanner
// inlined: footer, restoreButton, purge, refusalCard, emptyRows: above
// inlined: HLSpace.xs 0 of 2, font hlCaption 0 of 1, documents_outcome_dismiss: DocumentOutcomeBanner and the footer of Section
