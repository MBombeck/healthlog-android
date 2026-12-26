package dev.healthlog.android.screens.documents

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import dev.healthlog.android.models.documents.DocumentStoredFile
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadPreset
import dev.healthlog.android.models.documents.InboundDocument
import dev.healthlog.android.repositories.index
import dev.healthlog.android.screens.imaging.PickedFile
import dev.healthlog.android.screens.labs.LabScanPage
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.PostAuthenticationRouteInput
import dev.healthlog.android.stores.authenticatedRouteOwner
import dev.healthlog.android.stores.delete
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.ByteString

// Android only: the camera, the photos and the files are other apps. The lock
// takes the pages away while the person is there, and what they bring back has
// to arrive all the same. So the way in stands above the lock, and the upload
// sheet shows how it stands here.

/** What the vault asks of the phone. */
interface DocumentIntakePhone {
    fun pickFiles(types: List<String>)
    fun pickPhotos(max: Int)

    /** Whether there is a camera at all. */
    val hasCamera: Boolean

    /** Writes into [into]. False when no camera app answers. */
    fun takePhoto(into: File): Boolean
    fun chooseTarget(filename: String, mimeType: String)
}

/** Files on their way into the vault: chosen, photographed, or shared by another app. */
class DocumentIntake(private val container: AppContainer, private val context: Context) {
    /** Where a file is filed. */
    data class Target(
        val episodeId: String? = null,
        val preset: DocumentUploadPreset = DocumentUploadPreset.vault,
        /** Told each stored document, also one that was there before, so a form can link it and later throw away only its own. */
        val onStored: (DocumentStoredFile) -> Unit = {},
    )

    /** Who is signed in and whose record is open. A file is only stored for the ones it was taken for. */
    private data class Owner(val session: PostAuthenticationRouteInput.Owner, val record: String?)

    var phone: DocumentIntakePhone? = null

    /** The pages of a scan so far. */
    var pages: List<LabScanPage> by mutableStateOf(emptyList())
        private set

    /** What another app shared and nobody has said yes to. */
    internal var shared: List<PickedFile> by mutableStateOf(emptyList())
        private set
    var isUploading by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** The files the last import could not store, for another try without another trip through the picker. */
    var refused: List<DocumentUploadDraft> by mutableStateOf(emptyList())
        private set

    /** Moves with every import that stored everything: the sheet closes. */
    var completed by mutableIntStateOf(0)
        private set

    /** Moves with every share of another app, so the shell leads to the vault. */
    var arrivals by mutableIntStateOf(0)
        private set
    private var shownArrivals = 0
    var target by mutableStateOf(Target())
        private set
    private var owner: Owner? = null
    private var saving: InboundDocument? = null
    private var saveFailed: () -> Unit = {}

    private val store: DocumentsStore get() = container.documentsStore
    val hasCamera: Boolean get() = phone?.hasCamera == true

    /** Something waits for a word of the person: the upload sheet belongs on the screen. */
    val wantsSheet: Boolean get() = pages.isNotEmpty() || shared.isNotEmpty() || error != null
    val hasWaiting: Boolean get() = pages.isNotEmpty() || shared.isNotEmpty()

    private fun currentOwner(): Owner? {
        val session = container.authStore.authenticatedRouteOwner ?: return null
        val user = (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user
        return Owner(session, user?.accountAccess?.active?.accountId)
    }

    /** The sheet opens. What was taken for somebody else is not shown. */
    fun opened(target: Target) {
        val current = currentOwner()
        if (owner != null && owner != current) forget()
        // What another app shared before anybody was signed in goes to whoever says yes to it.
        owner = current
        this.target = target
    }

    /** Put away by the person. An upload under way goes on, and only a refusal brings the sheet back. */
    fun closed() = forget()

    private fun forget() {
        pages = emptyList()
        shared = emptyList()
        error = null
        refused = emptyList()
    }

    // MARK: - The sources

    fun pickFiles() {
        phone?.pickFiles(acceptedTypes(acceptedExtensions))
    }

    fun pickPhotos() {
        phone?.pickPhotos(maxPhotos)
    }

    fun takePhoto() {
        error = null
        photo.parentFile?.mkdirs()
        if (phone?.takePhoto(photo) != true) error = localized("documents.upload.scanError")
    }

    private val photo: File get() = File(context.cacheDir, "exports/scan/page.jpg")

    /** Every picked file counts, readable or not. */
    fun filesArrived(uris: List<Uri>) {
        val files = uris.map { PickedFile.of(context.contentResolver, it) }
        start { DocumentDropIntake.drafts(files, acceptedExtensions, target.episodeId, target.preset) }
    }

    fun photosArrived(uris: List<Uri>) = start {
        val drafts = uris.mapIndexedNotNull { index, uri ->
            DocumentImageEncoder.page(ImageDecoder.createSource(context.contentResolver, uri))?.let { draft(it.jpeg, "photo-${index + 1}.jpg", "image/jpeg") }
        }
        drafts to uris.size - drafts.size
    }

    fun photoArrived(taken: Boolean) {
        val file = photo
        if (!taken || !isOurs()) {
            // Some cameras write before they are asked to keep it.
            file.delete()
            return
        }
        Task {
            val page = DocumentImageEncoder.page(ImageDecoder.createSource(file))
            file.delete()
            if (page == null) error = localized("documents.upload.scanError") else pages = pages + page
        }
    }

    /** `ACTION_SEND`. Stays until somebody is signed in and has said yes. */
    fun sharedArrived(all: List<Uri>) {
        // Another app hands over what it owns, never a path or a file of this app.
        val uris = all.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority?.startsWith(context.packageName) != true }
        if (uris.isEmpty()) return
        forget()
        owner = currentOwner()
        shared = uris.map { PickedFile.of(context.contentResolver, it) }
        arrivals += 1
    }

    /** True once for each share, and only while its files still wait. */
    fun takeArrival(): Boolean {
        val isNew = arrivals != shownArrivals
        shownArrivals = arrivals
        return isNew && shared.isNotEmpty()
    }

    fun removePage(index: Int) {
        pages = pages.filterIndexed { position, _ -> position != index }
    }

    fun removeShared(index: Int) {
        shared = shared.filterIndexed { position, _ -> position != index }
    }

    // MARK: - The upload

    /** The pages of a scan become one PDF, shared files stay what they are. */
    fun uploadWaiting() {
        val scan = pages
        val files = shared
        start {
            val pdf = DocumentImageEncoder.pdf(scan)?.let { draft(it, "scan.pdf", DocumentDropIntake.pdf) }
            val (drafts, unreadable) = DocumentDropIntake.drafts(files, acceptedExtensions, target.episodeId, target.preset)
            listOfNotNull(pdf) + drafts to unreadable
        }
    }

    fun retry() {
        val drafts = refused
        start { drafts to 0 }
    }

    private fun draft(data: ByteString, filename: String, mimeType: String): DocumentUploadDraft =
        target.preset.draft(data, filename, mimeType, listOfNotNull(target.episodeId))

    private fun isOurs(): Boolean = owner != null && owner == currentOwner()

    /** Not bound to the page: that may be behind the lock by now. */
    private fun start(read: suspend () -> Pair<List<DocumentUploadDraft>, Int>) {
        if (isUploading || !isOurs()) return
        forget()
        isUploading = true
        // The form that asked, whatever opens the sheet meanwhile.
        val onStored = target.onStored
        Task {
            try {
                val (drafts, unreadable) = read()
                // Reading takes a moment, and another record may be open after it.
                if (!isOurs() || drafts.isEmpty() && unreadable == 0) return@Task
                show(store.importAll(drafts, unreadable, onStored))
            } finally {
                isUploading = false
            }
        }
    }

    private fun show(report: DocumentImportReport) {
        if (!isOurs()) return
        refused = report.refused
        error = if (report.outcome.failedCount == 0) null else DocumentUploadSheet.message(report.outcome)
        if (report.outcome.isComplete) completed += 1
    }

    val acceptedExtensions: List<String> get() = store.usage?.acceptedExtensions?.ifEmpty { null } ?: DocumentUploadSheet.fallbackExtensions

    // MARK: - Out

    /** "Download": the person chooses the folder first, then the original is written there. */
    fun save(document: InboundDocument, failed: () -> Unit) {
        saving = document
        saveFailed = failed
        phone?.chooseTarget(DocumentShareFile.filename(document.filename, document.mimeType), document.mimeType)
    }

    fun targetArrived(uri: Uri?) {
        val document = saving ?: return
        val failed = saveFailed
        saving = null
        saveFailed = {}
        if (uri == null) return
        Task {
            try {
                val data = store.original(document.id).first
                withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) } }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // The empty file the system made is no document.
                tryOrNull { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                failed()
            }
        }
    }

    companion object {
        const val maxPhotos = 10

        /** The types of the extensions, for the picker of the system. Never everything. */
        fun acceptedTypes(extensions: List<String>): List<String> =
            extensions.mapNotNull { DocumentDropIntake.mimeType("file.${it.removePrefix(".")}") }.distinct().ifEmpty { listOf(DocumentDropIntake.pdf, "image/jpeg", "image/png", "image/gif") }
    }
}

val LocalDocumentIntake = staticCompositionLocalOf<DocumentIntake?> { null }

/** The one above the lock, or one of its own where a page stands alone. */
@Composable
internal fun documentIntake(container: AppContainer): DocumentIntake {
    val context = LocalContext.current
    return LocalDocumentIntake.current ?: remember(container) { DocumentIntake(container, context) }
}

/** Asks the phone for [intake]. Once for the whole app, above the lock. */
@Composable
fun DocumentIntakeLaunchers(intake: DocumentIntake) {
    val context = LocalContext.current
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) intake.filesArrived(it) }
    val photos = rememberLauncherForActivityResult(PickMultipleVisualMedia(DocumentIntake.maxPhotos)) { if (it.isNotEmpty()) intake.photosArrived(it) }
    val camera = rememberLauncherForActivityResult(TakePicture()) { intake.photoArrived(it) }
    val target = rememberLauncherForActivityResult(StartActivityForResult()) { intake.targetArrived(it.data?.data) }
    DisposableEffect(intake) {
        val phone = object : DocumentIntakePhone {
            override val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
            override fun pickFiles(types: List<String>) = launching { files.launch(types.toTypedArray()) }
            override fun pickPhotos(max: Int) = launching { photos.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            override fun takePhoto(into: File): Boolean = launched { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", into)) }
            override fun chooseTarget(filename: String, mimeType: String) = launching {
                target.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mimeType).putExtra(Intent.EXTRA_TITLE, filename))
            }
        }
        intake.phone = phone
        onDispose { if (intake.phone === phone) intake.phone = null }
    }
}

private fun launching(launch: () -> Unit) {
    launched(launch)
}

/** A phone without an app for it does nothing. */
private fun launched(launch: () -> Unit): Boolean = try {
    launch()
    true
} catch (_: ActivityNotFoundException) {
    false
}
