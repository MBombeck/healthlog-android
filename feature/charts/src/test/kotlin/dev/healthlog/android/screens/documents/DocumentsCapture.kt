package dev.healthlog.android.screens.documents

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.screens.DOCUMENTS
import dev.healthlog.android.screens.FiledRecordsCapture
import dev.healthlog.android.screens.RecordsWorld
import dev.healthlog.android.screens.RecordsWorld.State
import dev.healthlog.android.screens.jpeg
import dev.healthlog.android.screens.paper
import dev.healthlog.android.screens.readsDocuments
import dev.healthlog.android.screens.withVault
import dev.healthlog.android.screens.withVisits
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.testing.capture.CaptureVariant
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The vault in every state, opened over the functions the app uses. */
class DocumentsCapture(variant: CaptureVariant) : FiledRecordsCapture(variant) {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun vault(assist: Boolean = false, used: Long = 41_000_000, change: RecordsWorld.() -> Unit = {}) = world { withVault(assist, used).withVisits().change() }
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
            waitForText("documents.filter.allKinds")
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

    // MARK: - One document

    @Test fun detail() {
        val world = vault()
        page("document", DocumentRoute(world.document("d1")), world, "documents.detail.preview.image")
    }

    @Test fun detailRead() {
        val world = vault(assist = true).readsDocuments()
        page("document-read", DocumentRoute(world.document("d5")), world, "documents.detail.summary")
    }

    @Test fun detailBelow() {
        val world = vault(assist = true).readsDocuments()
        page("document-read-below", DocumentRoute(world.document("d5")), world, "documents.detail.summary") { show("related.row.medication") }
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
            show("documents.detail.reviewFacts")
            tap("documents.detail.reviewFacts")
            waitFor("documents.review.fact")
        }
    }

    @Test fun chat() {
        val world = vault(assist = true).readsDocuments()
        page("document-chat", DocumentRoute(world.document("d5")), world, "documents.detail.summary") {
            tap("documents.chat.open")
            waitFor("documents.chat.transcript")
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
        val intake = intake(world)
        page("documents-upload-scan", MoreRoute.documents, world, "documents.list.row", intake) {
            tap("documents.toolbar.upload")
            repeat(2) {
                tap(if (it == 0) "documents.upload.scan" else "documents.upload.nextPage")
                runOnIdle { intake.photoArrived(true) }
                waitUntil(TIMEOUT) { waitForIdle(); intake.pages.size == it + 1 }
            }
        }
    }

    @Test fun uploadFull() {
        val world = vault(used = 100_000_000)
        page("documents-upload-full", MoreRoute.documents, world, "documents.list.row", intake(world)) {
            tap("documents.toolbar.upload")
            waitFor("documents.upload.error")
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
        override fun pickFiles(types: List<String>) = Unit
        override fun pickPhotos(max: Int) = Unit
        override fun takePhoto(into: File): Boolean {
            into.writeBytes(paper().jpeg())
            return true
        }

        override fun chooseTarget(filename: String, mimeType: String) = Unit
    }
}

/** What another app would hand over. */
internal fun sharedFiles(context: Context, vararg names: String): List<Uri> = names.map { name ->
    Uri.parse("content://other.app/${Uri.encode(name)}").also { shadowOf(context.contentResolver).registerInputStreamSupplier(it) { "%PDF-1.4".byteInputStream() } }
}
