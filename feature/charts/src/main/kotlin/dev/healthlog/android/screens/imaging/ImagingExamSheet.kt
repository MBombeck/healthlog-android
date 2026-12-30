package dev.healthlog.android.screens.imaging

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormField
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.documents.DocumentImportOutcome
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.documents.DocumentOperationError
import dev.healthlog.android.models.documents.DocumentUploadDraft
import dev.healthlog.android.models.documents.DocumentUploadError
import dev.healthlog.android.models.documents.DocumentUploadPreset
import dev.healthlog.android.models.imaging.ImagingExam
import dev.healthlog.android.models.imaging.ImagingExamCreate
import dev.healthlog.android.models.imaging.ImagingExamDocument
import dev.healthlog.android.models.imaging.ImagingModality
import dev.healthlog.android.models.imaging.ImagingPermissions
import dev.healthlog.android.models.imaging.ImagingSide
import dev.healthlog.android.models.imaging.ImagingTextLimit
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.screens.documents.DocumentFormat
import dev.healthlog.android.screens.documents.DocumentKindMeta
import dev.healthlog.android.screens.documents.DocumentUploadSheet
import dev.healthlog.android.screens.documents.PickedDrafts
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.services.RecordFiling
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DocumentsStore
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.stores.imagingStore
import dev.healthlog.android.stores.uploadReturningId
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.FileTooLarge
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.readWithin
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString

/** The `@State` of the form. */
internal class ImagingExamState(private val container: AppContainer, val exam: ImagingExam?, val permissions: ImagingPermissions) {
    private val store = container.imagingStore

    /** The zone of the account when the form opened. */
    val calendar: Calendar = ProfileDay.calendar(ProfileDay.timeZone)
    val range = ImagingPresentation.pickerRange(calendar)
    private val initial = ImagingExamDraft(exam, calendar)
    var draft by mutableStateOf(initial)
    private val filing = RecordFiling<ImagingExamCreate, ImagingExam>()
    var saveError: String? by mutableStateOf(null)
        private set
    private var added: Map<String, ImagingLinkedFile> by mutableStateOf(emptyMap())
    private var uploads by mutableStateOf(ImagingSheetUploads())
    var isUploading by mutableStateOf(false)
        private set
    var uploadError: String? by mutableStateOf(null)
        private set

    /** The files the last upload could not store. They are on this side already, so another try needs no second trip through the picker. */
    var refused: List<DocumentUploadDraft> by mutableStateOf(emptyList())
        private set
    private var isSaving = false
    private var hasLeft = false
    val documentsOn: Boolean get() = container.moduleGate.isEnabled(ModuleKey.inboundDocuments)
    val documents: DocumentsRepository get() = container.bodyData.documentsRepo
    val vault: DocumentsStore get() = container.documentsStore

    /** A file that was uploaded is input too. */
    val isDirty: Boolean get() = draft != initial || !uploads.isEmpty

    /** In the order they were linked. One this person may not see is kept and not shown. */
    val linkedFiles: List<ImagingLinkedFile>
        get() {
            val own = exam?.documents.orEmpty().filter { it.isVisible }.associate { it.id to ImagingLinkedFile(it) }
            return draft.documentIds.mapNotNull { own[it] ?: added[it] }
        }

    fun toggle(file: ImagingLinkedFile, isOn: Boolean) {
        if (isOn) added = added + (file.id to file)
        draft = if (isOn) draft.link(file.id) else draft.unlink(file.id)
    }

    /** Into the vault as a part of this exam, on its day. No model reads it by itself. */
    suspend fun upload(files: List<PickedFile>) = uploading {
        val preset = DocumentUploadPreset.imaging(day = draft.dayKey(calendar))
        uploadAll(PickedDrafts.of(files, container.documentsStore.usage) { file, data -> preset.draft(data, file.name, file.mimeType) })
    }

    /** Exactly what was refused. */
    suspend fun retry() {
        val drafts = refused
        uploading { uploadAll(PickedDrafts(drafts)) }
    }

    private suspend fun uploading(work: suspend () -> Unit) {
        if (isUploading) return
        isUploading = true
        try {
            work()
        } finally {
            isUploading = false
            discardIfLeft()
        }
    }

    /** Stores every file, then says what happened to all of them, the unreadable ones too. */
    private suspend fun uploadAll(picked: PickedDrafts) {
        if (picked.isEmpty) return
        val (drafts, unreadable, tooLarge) = picked
        uploadError = null
        refused = emptyList()
        val failures = tooLarge.toMutableList<DocumentOperationError>()
        val again = mutableListOf<DocumentUploadDraft>()
        for (file in drafts) {
            container.documentsStore.uploadReturningId(file).fold(
                onSuccess = { stored ->
                    uploads = uploads.note(stored)
                    if (stored.id !in added) added = added + (stored.id to ImagingLinkedFile(stored.id, file.filename, file.documentDate))
                    draft = draft.link(stored.id)
                },
                onFailure = {
                    failures += it as? DocumentOperationError ?: DocumentOperationError.Upload(DocumentUploadError.Generic(LogSanitizer.redact(it.toString())))
                    again += file
                },
            )
        }
        val outcome = DocumentImportOutcome(selected = picked.selected, uploaded = drafts.size - again.size, unreadable = unreadable, failures = failures)
        refused = again
        uploadError = if (outcome.failedCount == 0) null else uploadSentence(outcome)
    }

    /** True closes the sheet. */
    suspend fun save(): Boolean {
        isSaving = true
        try {
            return saveExam()
        } finally {
            isSaving = false
            discardIfLeft()
        }
    }

    private suspend fun saveExam(): Boolean {
        saveError = null
        val saved = if (exam != null) {
            draft.patch(`for` = exam, calendar)?.let { store.update(exam, it) }
        } else {
            draft.createBody(calendar)?.let { body ->
                // A first answer that was lost does not file the exam twice.
                filing.save(body, create = store::create) { landed -> draft.patch(`for` = landed, calendar)?.let { store.update(landed, it) } }
            }
        }
        if (saved == null) {
            saveError = store.lastError ?: localized("imaging.saveFailed")
            return false
        }
        cleanUp(keeping = draft.documentIds)
        return true
    }

    /**
     * The form is gone: closed, or taken away by the lock of the app. What is
     * still on its way is waited for, or a file would lie in the vault that
     * belongs to nothing.
     */
    fun leave() {
        hasLeft = true
        discardIfLeft()
    }

    private fun discardIfLeft() {
        if (hasLeft && !isUploading && !isSaving) cleanUp(keeping = emptyList())
    }

    /** Runs once for each file: what is settled is forgotten. */
    private fun cleanUp(keeping: List<String>) {
        val ids = uploads.leftBehind(keeping)
        uploads = ImagingSheetUploads()
        if (ids.isEmpty()) return
        Task {
            ImagingSheetUploads.trash(ids, using = container.bodyData.documentsRepo)
            container.documentsStore.load()
        }
    }
}

/** Every way into the vault says the same. One reason speaks for itself. Of a mixed result the ratio is said, not the first thing that broke. */
internal fun uploadSentence(outcome: DocumentImportOutcome): String = when {
    outcome.uploaded > 0 -> localized("documents.upload.partial", outcome.uploaded, outcome.selected)
    outcome.failures.isNotEmpty() -> uploadSentence(outcome.failures.first())
    else -> localized("documents.upload.unreadable", outcome.unreadable)
}

internal fun uploadSentence(error: Throwable): String = (error as? DocumentOperationError)?.let { DocumentUploadSheet.message(it) } ?: localized("documents.error.generic")

/** A file chosen in the picker of the system, read when it goes out. */
internal class PickedFile(
    val name: String,
    val mimeType: String,
    /** Throws [FileTooLarge] for more than so many bytes. Null when it cannot be read. */
    val read: suspend (limit: Long) -> ByteString?,
) {
    companion object {
        fun of(resolver: ContentResolver, uri: Uri): PickedFile {
            val mimeType = resolver.getType(uri) ?: "application/octet-stream"
            val name = tryOrNull {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }
            return PickedFile(name ?: uri.lastPathSegment ?: "file", mimeType) { limit -> read(resolver, uri, limit) }
        }

        /** The one way a picked file comes into the app: as far as [limit] and no further. */
        suspend fun read(resolver: ContentResolver, uri: Uri, limit: Long): ByteString? = withContext(Dispatchers.IO) {
            try {
                resolver.openInputStream(uri)?.readWithin(limit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (tooLarge: FileTooLarge) {
                throw tooLarge
            } catch (_: Exception) {
                null
            }
        }

        val accepted = arrayOf("application/pdf", "image/*")
    }
}

/** Files an exam, or changes the one in [exam]. */
@Composable
fun ImagingExamSheet(container: AppContainer, exam: ImagingExam?, permissions: ImagingPermissions) {
    ImagingExamSheet(remember(exam?.id) { ImagingExamState(container, exam, permissions) })
}

@Composable
internal fun ImagingExamSheet(state: ImagingExamState) {
    val exam = state.exam
    val canSave = state.draft.canSave && !state.isUploading
    DisposableEffect(state) { onDispose { state.leave() } }
    HLSheetScaffold(
        localizedString(if (exam == null) "imaging.createTitle" else "imaging.editTitle"),
        action = if (exam == null) HLSheetAction.add(canSave) { state.save() } else HLSheetAction.save(canSave) { state.save() },
        isDirty = state.isDirty,
        // The upload runs in this sheet, not in one on top of it: while it does, there is no way past it.
        isBusy = state.isUploading, onClose = state::leave,
    ) {
        HLForm(Modifier.testTag("imaging.sheet")) {
            state.FieldsSection()
            state.TextSection()
            if (state.documentsOn) state.DocumentsSection()
            state.saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

@Composable
private fun ImagingExamState.FieldsSection() = Section {
    val choices = buildList {
        if (draft.modality == null) add(null)
        addAll(ImagingModality.known)
        // One this app does not know stays selectable as itself.
        (exam?.modality as? ImagingModality.Unrecognized)?.let(::add)
    }
    HLFormPicker(localizedString("imaging.form.modality"), draft.modality, { draft = draft.copy(modality = it) }, choices, Modifier.testTag("imaging.field.modality")) {
        it?.label ?: localizedString("imaging.form.choose")
    }
    DatePicker(
        draft.day, { draft = draft.copy(day = it) }, Modifier.testTag("imaging.field.date"), displayedComponents = setOf(DatePickerComponent.date), earliest = range.start, latest = range.endInclusive,
        zone = calendar.timeZone,
    ) { HLRowTitle(localizedString("imaging.form.date")) }
    LimitedField("imaging.form.bodyPart", draft.bodyPart, ImagingTextLimit.bodyPart, "imaging.field.bodyPart") { draft = draft.copy(bodyPart = it) }
    HLFormPicker(localizedString("imaging.form.side"), draft.side, { draft = draft.copy(side = it) }, listOf(null) + ImagingSide.entries, Modifier.testTag("imaging.field.side")) {
        it?.label ?: localizedString("imaging.form.sideNone")
    }
}

@Composable
private fun ImagingExamState.TextSection() = Section {
    LimitedField("imaging.form.facility", draft.facility, ImagingTextLimit.facility, "imaging.field.facility") { draft = draft.copy(facility = it) }
    LimitedField("imaging.form.requestingDoctor", draft.requestingDoctor, ImagingTextLimit.requestingDoctor, "imaging.field.requestingDoctor") {
        draft = draft.copy(requestingDoctor = it)
    }
    HLFormField(localizedString("imaging.form.conclusion")) {
        TextField(
            localizedString("Optional"), draft.conclusion, { draft = draft.copy(conclusion = ImagingExamDraft.capped(it, at = ImagingTextLimit.conclusion)) },
            Modifier.testTag("imaging.field.conclusion"), growsVertically = true, minLines = 2, maxLines = 8,
        )
    }
}

/** No longer than the server takes. */
@Composable
private fun LimitedField(key: String, text: String, limit: Int, tag: String, onChange: (String) -> Unit) = HLFormField(localizedString(key)) {
    TextField("", text, { onChange(ImagingExamDraft.capped(it, at = limit)) }, Modifier.testTag(tag), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
}

@Composable
private fun ImagingExamState.DocumentsSection() = Section(header = { HLSectionHeader(localizedString("imaging.form.documents")) }) {
    val stack = LocalHlSheetStack.current
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris -> Task { upload(uris.map { PickedFile.of(resolver, it) }) } }
    for (file in linkedFiles) {
        key(file.id) {
            val remove = HLDeleteAction.undoable { toggle(file, isOn = false) }
            HlSwipeDelete(remove) { row ->
                Row(row, Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ImagingFileRow(file) }
                    HLDeleteButton(HLDeleteButton.Form.remove, remove)
                }
            }
        }
    }
    if (permissions.canPickDocuments) {
        val title = localizedString("imaging.form.pick")
        HLSettingsActionRow(title, HLSettingsActionRow.Presents.push, Modifier.testTag("imaging.documents.pick")) {
            stack?.push(title) { ImagingDocumentPickerScreen(documents, vault, draft.documentIds.toSet(), onToggle = ::toggle) }
        }
    }
    if (permissions.canUploadDocuments) {
        HLSettingsActionRow(localizedString("imaging.form.upload"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("imaging.documents.upload"), enabled = !isUploading) {
            picker.launch(PickedFile.accepted)
        }
    }
    if (isUploading) HLInlineProgress(localizedString("documents.upload.uploading"))
    uploadError?.let { HLFormErrorText(it, Modifier.testTag("documents.upload.error")) }
    if (refused.isNotEmpty() && !isUploading) {
        HLButton(localizedString("async.list.error.retry"), Modifier.testTag("documents.upload.retry"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary) { Task { retry() } }
    }
}

/** A document as the form links it. */
data class ImagingLinkedFile(val id: String, val label: String?, val date: String?) {
    constructor(document: ImagingExamDocument) : this(document.id, document.label, document.date)

    val title: String get() = label ?: localized("documents.card.untitled")
    val dateText: String? get() = date?.let(DocumentFormat::calendarDate)
}

@Composable
fun ImagingFileRow(file: ImagingLinkedFile, modifier: Modifier = Modifier, kind: DocumentKind = DocumentKind.imaging) =
    HLRow(file.title, modifier.testTag("imaging.document.row"), detail = file.dateText, leading = { HLRowGlyph(DocumentKindMeta.icon(kind)) })

// omitted: DocumentUploadSheet, showUpload: the sheet of the vault comes with the documents, and with it the camera, the storage in use and the refusal of a full vault before a file is chosen; until then the row opens the file picker of the system, which holds photos and files
// inlined: capped: LimitedField
// inlined: sheet: the file picker of the system opens over the form
