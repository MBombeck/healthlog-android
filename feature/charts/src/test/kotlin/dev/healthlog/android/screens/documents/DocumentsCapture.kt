package dev.healthlog.android.screens.documents

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.RecordSettingsRepository
import dev.healthlog.android.screens.DOCUMENTS
import dev.healthlog.android.screens.FiledRecordsCapture
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.RecordsWorld.State
import dev.healthlog.android.screens.jpeg
import dev.healthlog.android.screens.paper
import dev.healthlog.android.screens.readsDocuments
import dev.healthlog.android.screens.withVault
import dev.healthlog.android.screens.withVisits
import dev.healthlog.android.screens.withoutSummary
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.thumbnail
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The vault in every state, opened over the functions the app uses. */
@Config(sdk = [ScreenCapture.SDK], shadows = [PaperPdfRenderer::class, PaperPdfRenderer.Page::class])
class DocumentsCapture(variant: CaptureVariant) : FiledRecordsCapture(variant) {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    /** The small pictures are there from the start: one that comes later moves the words of its row. */
    private fun vault(assist: Boolean = false, used: Long = 41_000_000, change: RecordsWorld.() -> Unit = {}) = world { withVault(assist, used).withVisits().change() }.also {
        runBlocking {
            it.container.documentsStore.load()
            for (document in it.container.documentsStore.documents) it.container.documentsStore.thumbnail(document)
        }
    }
    private fun RecordsWorld.document(id: String): InboundDocument {
        runBlocking { container.documentsStore.load() }
        return container.documentsStore.documents.first { it.id == id }
    }

    private fun intake(world: RecordsWorld) = DocumentIntake(world.container, context).apply { phone = FakePhone() }

    // MARK: - The list

    @Test fun list() {
        page("documents", MoreRoute.documents, vault(), "documents.list.row")
    }

    @Test fun filters() {
        page("documents-filter", MoreRoute.documents, vault(), "documents.list.row") {
            tap("documents.toolbar.filter")
            waitForText("documents.selection.select")
        }
    }

    @Test fun selection() {
        page("documents-selection", MoreRoute.documents, vault(), "documents.list.row") {
            tap("documents.toolbar.filter")
            tap("documents.toolbar.select")
            tap("documents.list.row")
            waitFor("documents.bulk.delete")
        }
    }

    @Test fun empty() {
        page("documents-empty", MoreRoute.documents, vault { instead["GET $DOCUMENTS"] = 200 to """{"documents":[],"nextCursor":null}""" }, "documents.empty.add")
    }

    @Test fun nothingFound() {
        val world = vault()
        page("documents-no-match", MoreRoute.documents, world, "documents.list.row") {
            world.instead["GET $DOCUMENTS"] = 200 to """{"documents":[],"nextCursor":null}"""
            onNode(hasSetTextAction()).performTextInput("Rechnung")
            waitForText("documents.empty.noMatchesTitle")
        }
    }

    @Test fun loading() {
        page("documents-loading", MoreRoute.documents, world(State.silent), settled = null)
    }

    @Test fun failed() {
        page("documents-failed", MoreRoute.documents, world(State.refused), settled = null) { waitForText("async.list.error.title") }
    }

    @Test fun offline() {
        val world = vault()
        world.document("d5")
        world.goOffline()
        page("documents-offline", MoreRoute.documents, world, "documents.list.row")
    }

    @Test fun ofOneCondition() {
        page("documents-condition", EpisodeDocumentsRoute("c1"), vault(), "documents.list.row")
    }

    @Test fun deleted() {
        page("documents-deleted", RecentlyDeletedDocumentsRoute, vault(), "documents.trash.row.x1")
    }

    @Test fun deletedEmpty() {
        page("documents-deleted-empty", RecentlyDeletedDocumentsRoute, vault { instead["$DOCUMENTS/deleted"] = 200 to """{"documents":[],"graceDays":30}""" }, settled = null) { waitForText("documents.trash.emptyTitle") }
    }

    /** What could not be done says so above the rows, and goes when it was read. */
    @Test fun refused() {
        val world = vault(used = 85_000_000) { instead["DELETE $DOCUMENTS/d5"] = 503 to "{}" }
        page("documents-refused", MoreRoute.documents, world, "documents.list.row") {
            runOnIdle { Task { world.container.documentsStore.delete(world.document("d5"), undoMessage = localized("documents.toast.deleted")) } }
            waitFor("documents.outcome.banner")
        }
    }

    /** What did not come back says so above the rows. */
    @Test fun restoreRefused() {
        val world = vault { instead["POST $DOCUMENTS/x1/restore"] = 503 to "{}" }
        page("documents-restore-refused", RecentlyDeletedDocumentsRoute, world, "documents.trash.row.x1") {
            onNodeWithTag("documents.trash.row.x1", useUnmergedTree = true).performTouchInput { longClick() }
            tap("documents.trash.restore.x1")
            waitFor("documents.trash.outcome")
        }
    }

    /** The guardian of a managed profile decides here whether its documents are read by themselves. Alone: nothing here can act for another record yet. */
    @Test fun guardian() {
        val world = vault { instead["GET record-settings/documents"] = 200 to """{"settings":{"autoAiRead":true}}""" }
        val repository = RecordSettingsRepository(world.container.api)
        capture("documents-guardian", before = {
            waitFor("documents.managed.autoRead")
            waitUntil(TIMEOUT) { waitForIdle(); onAllNodes(isOn()).fetchSemanticsNodes().isNotEmpty() }
        }) { HLPage { ManagedProfileDocumentSettingsSection(repository) } }
    }

    @Test fun switchedOff() {
        val world = world(modules = """"labs":true,"inboundDocuments":false""") { withVault() }
        runBlocking { world.container.moduleGate.load() }
        page("documents-opt-in", MoreRoute.documents, world, "documents.optIn.enable")
    }

    /** The documents of an episode, on the page of the episode. */
    @Test fun episode() {
        val world = vault()
        capture("documents-episode-card", before = { waitFor("documents.episodeCard.row") }) { HLPage { EpisodeDocumentsCard(world.container, "c1") {} } }
    }

    @Test fun episodeLink() {
        val world = vault()
        capture("documents-episode-link", before = {
            waitFor("documents.episodeCard.link")
            show("documents.episodeCard.link")
            tap("documents.episodeCard.link")
            waitFor("documents.linkPicker.row")
        }) { HLPage { EpisodeDocumentsCard(world.container, "c1") {} } }
    }

    // MARK: - One document

    @Test fun detail() {
        val world = vault()
        page("document", DocumentRoute(world.document("d1")), world, "documents.detail.preview.image")
    }

    @Test fun detailRead() {
        val world = vault(assist = true).readsDocuments()
        page("document-read", DocumentRoute(world.document("d5")), world, "documents.detail.summary") { waitFor("documents.detail.preview.pdf") }
    }

    @Test fun detailBelow() {
        val world = vault(assist = true).readsDocuments()
        page("document-read-below", DocumentRoute(world.document("d5")), world, "documents.detail.summary") {
            // It is taller than what stands there while it loads, and would push the page on.
            waitFor("documents.detail.preview.pdf")
            waitFor("visits.suggestion")
            show("related.row.medication")
        }
    }

    @Test fun detailMenu() {
        val world = vault(assist = true).readsDocuments()
        page("document-menu", DocumentRoute(world.document("d5")), world, "documents.detail.summary") { tap("documents.detail.menu") }
    }

    @Test fun noPreview() {
        val world = vault { files.remove("$DOCUMENTS/d1/original"); instead["$DOCUMENTS/d1/original"] = 503 to "{}" }
        page("document-no-preview", DocumentRoute(world.document("d1")), world, "documents.detail.preview.none")
    }

    @Test fun review() {
        val world = vault(assist = true).readsDocuments()
        page("document-review", DocumentRoute(world.document("d5")), world, "documents.detail.summary") {
            waitFor("documents.detail.preview.pdf")
            show("documents.detail.reviewFacts")
            tap("documents.detail.reviewFacts")
            waitFor("documents.review.fact")
        }
    }

    /** The fields of a value that is taken over, and why the server did not take it. */
    @Test fun reviewEdit() {
        val world = vault(assist = true) {
            instead["$DOCUMENTS/d5/confirm"] = 200 to """{"approved":[],"rejected":[],"needsReview":[],"failed":[{"factId":"f1","reason":"observation.unitMismatch"}]}"""
        }.readsDocuments()
        page("document-review-edit", DocumentRoute(world.document("d5")), world, "documents.detail.summary") {
            waitFor("documents.detail.preview.pdf")
            show("documents.detail.reviewFacts")
            tap("documents.detail.reviewFacts")
            waitFor("documents.review.decision")
            val trigger = hasClickAction() and hasAnyAncestor(hasTestTag("documents.review.decision"))
            val approve = hasText(localized("documents.review.approve")) and hasClickAction()
            onAllNodes(trigger, useUnmergedTree = true).onFirst().performClick()
            waitUntil(TIMEOUT) {
                waitForIdle()
                onAllNodes(approve).fetchSemanticsNodes().isNotEmpty()
            }
            onAllNodes(approve).onLast().performClick()
            tap("documents.review.edit")
            tap("hl.sheet.confirm")
            show("documents.review.failure")
        }
    }

    /** What the page says about a scan nobody could read, a letter from an archive and values nobody has looked for yet. */
    @Test fun notes() {
        val world = vault {
            val key = "GET $DOCUMENTS/d1"
            instead[key] = 200 to checkNotNull(instead[key]).second.dropLast(1) + ""","lastIndexOutcome":"ocr-failed","sourceSystem":"PAPERLESS","sourceUrl":"https://archive.example/documents/7"}"""
        }
        page("document-ocr-failed", DocumentRoute(world.document("d1")), world, "documents.detail.ocrFailed") { tap("documents.detail.menu") }
    }

    @Test fun labValues() {
        val world = vault {
            val key = "GET $DOCUMENTS/d5"
            instead[key] = 200 to """{"id":"d5","kind":"LAB_RESULT","title":"Laborbericht","filename":"scan-d5.pdf","mimeType":"application/pdf","byteSize":184320,"status":"STORED","documentDate":"2026-11-18","servingClass":"inline","hasContentIndex":true,"contentIndexSource":"ocr","sourceSystem":"REPORT_SCHEDULE","createdAt":"2026-11-18T10:00:00.000Z","updatedAt":"2026-11-18T10:00:00.000Z","facts":[],"related":[],"extractionIncomplete":true}"""
            instead["POST $DOCUMENTS/d5/lab-values"] = 503 to "{}"
        }.readsDocuments()
        UserDefaults.standard.set(UserDefaults.standard.string(ServerFeatureKeys.defaultsKey) + "\n" + ServerFeatureKey.documentLabValues.rawValue, forKey = ServerFeatureKeys.defaultsKey)
        page("document-lab-values", DocumentRoute(world.document("d5")), world, "documents.detail.readLabValues") {
            waitFor("documents.detail.preview.pdf")
            show("documents.detail.readLabValues")
            tap("documents.detail.readLabValues")
            show("documents.detail.labValuesMessage")
        }
    }

    @Test fun conditions() {
        val world = vault()
        page("document-conditions", DocumentRoute(world.document("d1")), world, "documents.detail.linkCondition") {
            waitFor("documents.detail.preview.image")
            show("documents.detail.linkCondition")
            tap("documents.detail.linkCondition")
            waitForText("documents.detail.conditionsSheetTitle")
        }
    }

    /** What a model proposes is taken over line by line. */
    @Test fun suggestion() {
        val world = vault(assist = true) {
            instead["$DOCUMENTS/d5/suggest"] = 200 to """{"suggestions":{"title":"Blutbild November","kind":"LAB_RESULT","documentDate":"2026-11-17"}}"""
        }.withoutSummary().readsDocuments()
        page("document-suggestion-loading", DocumentRoute(world.document("d5")), world, "documents.assist.section") {
            waitFor("documents.detail.preview.pdf")
            show("documents.assist.suggest")
            tap("documents.assist.suggest")
            show("documents.assist.review")
        }
    }

    @Test fun printedText() {
        val world = vault(assist = true) { instead["$DOCUMENTS/d5/summary"] = 200 to """{"text":"LDL-Cholesterin 131 mg/dl. TSH 1,2 mIU/l."}""" }.withoutSummary().readsDocuments()
        page("document-text-loading", DocumentRoute(world.document("d5")), world, "documents.assist.section") {
            waitFor("documents.detail.preview.pdf")
            show("documents.summary.showText")
            tap("documents.summary.showText")
            waitForText("LDL-Cholesterin 131")
            show("documents.summary.panel")
        }
    }

    @Test fun chat() {
        val world = vault(assist = true).readsDocuments()
        page("document-chat", DocumentRoute(world.document("d5")), world, "documents.detail.summary") {
            tap("documents.chat.open")
            waitFor("documents.chat.transcript")
            waitUntil(TIMEOUT) { waitForIdle(); onAllNodes(hasContentDescription("116 mg/dl", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    // MARK: - Upload

    @Test fun upload() {
        val world = vault()
        page("documents-upload", MoreRoute.documents, world, "documents.list.row", intake(world)) {
            tap("documents.toolbar.upload")
            waitFor("documents.upload.scan")
        }
    }

    @Test fun uploadScan() {
        val world = vault()
        val phone = FakePhone()
        val intake = intake(world).apply { this.phone = phone }
        page("documents-upload-scan", MoreRoute.documents, world, "documents.list.row", intake) {
            tap("documents.toolbar.upload")
            repeat(2) {
                val row = if (it == 0) "documents.upload.scan" else "documents.upload.nextPage"
                show(row)
                // A sheet still on its way up is not where the finger lands.
                waitUntil(TIMEOUT) {
                    if (phone.photos == it) tap(row)
                    phone.photos > it
                }
                runOnIdle { intake.photoArrived(true) }
                waitUntil(TIMEOUT) { waitForIdle(); intake.pages.size == it + 1 }
            }
        }
    }

    @Test fun uploadFull() {
        val world = vault(used = 100_000_000)
        page("documents-upload-full", MoreRoute.documents, world, "documents.list.row", intake(world)) {
            tap("documents.toolbar.upload")
            waitUntil(20_000) { onAllNodes(hasTestTag("documents.usage") and hasAnyAncestor(hasTestTag("documents.upload.sheet"))).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("documents.upload.error").assertDoesNotExist()
        }
    }

    @Test fun uploadRefused() {
        val world = vault { instead["POST $DOCUMENTS"] = 503 to "{}" }
        val intake = intake(world)
        intake.sharedArrived(sharedFiles(context, "Arztbrief.pdf"))
        page("documents-upload-refused", MoreRoute.documents, world, "documents.upload.waiting", intake) {
            tap("documents.upload.confirm")
            waitFor("documents.upload.retry")
        }
    }

    @Test fun shared() {
        val world = vault()
        val intake = intake(world)
        intake.sharedArrived(sharedFiles(context, "Arztbrief.pdf", "Blatt 2.pdf"))
        page("documents-shared", MoreRoute.documents, world, "documents.upload.waiting", intake)
    }

    /** The camera of the test writes a page where it is told to. */
    private class FakePhone : DocumentIntakePhone {
        override val hasCamera = true
        var photos = 0
        override fun pickFiles(types: List<String>) = Unit
        override fun pickPhotos(max: Int) = Unit
        override fun takePhoto(into: File): Boolean {
            into.writeBytes(paper().jpeg())
            photos += 1
            return true
        }

        override fun chooseTarget(filename: String, mimeType: String) = Unit
    }
}

/** What another app would hand over. */
internal fun sharedFiles(context: Context, vararg names: String): List<Uri> = names.map { name ->
    Uri.parse("content://other.app/${Uri.encode(name)}").also { shadowOf(context.contentResolver).registerInputStreamSupplier(it) { "%PDF-1.4".byteInputStream() } }
}
