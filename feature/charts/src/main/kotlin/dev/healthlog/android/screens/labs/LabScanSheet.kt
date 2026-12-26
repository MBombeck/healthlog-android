package dev.healthlog.android.screens.labs

import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.labs.LabsOCRFailure
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.LabScanStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.documentExternalAIConsentGranted
import dev.healthlog.android.stores.labsStore
import dev.healthlog.android.stores.openSettings
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString

/** The `@State` of the sheet. */
internal class LabScanState(private val container: AppContainer) {
    val scan = LabScanStore(container.labsStore, container.bodyData.labsOCRRepo)
    val server = LabServerScanFlow(container.bodyData.labsOCRRepo)

    /** Why no report can be read here, or null. */
    val refusal: LabsOCRFailure?
        get() = when {
            !container.aiCapabilityGate.offersEntryPoint(AICapabilityKey.labsOcr) -> LabsOCRFailure.unavailable
            !container.documentExternalAIConsentGranted -> LabsOCRFailure.consentRequired
            !container.aiCapabilityGate.isAvailable(AICapabilityKey.labsOcr) || !server.serverCanRead -> LabsOCRFailure.unavailable
            else -> null
        }
    val isReviewing: Boolean get() = scan.step == LabScanStore.Step.review || scan.step == LabScanStore.Step.saving
}

/** A report on paper or as a PDF: read by the server, looked through by the person, then saved. */
@Composable
fun LabScanSheet(container: AppContainer) = LabScanSheet(container, remember { LabScanState(container) })

@Composable
internal fun LabScanSheet(container: AppContainer, state: LabScanState) {
    LaunchedEffect(state) {
        // Without it nobody knows whose consent counts. The start reads it, but not when it began without a network.
        if (container.aiProviderStore.config == null) container.aiProviderStore.load()
        state.server.loadCapability()
    }
    DisposableEffect(state) { onDispose { state.server.stop() } }
    val dismiss = LocalDismiss.current
    HLSheetScaffold(
        localizedString(if (state.isReviewing) "labs.scan.reviewTitle" else "labs.scan.title"),
        action = if (state.isReviewing) HLSheetAction.confirm(localizedString("labs.scan.save"), state.scan.canCommit) { state.scan.commit() } else HLSheetAction.none,
        // What was read and corrected is not thrown away by a swipe.
        isDirty = state.isReviewing,
    ) {
        when (state.scan.step) {
            LabScanStore.Step.chooser -> {
                val refusal = state.refusal
                when {
                    !state.server.hasAsked -> HlStateFreeArea { ProgressView() }
                    refusal == null -> state.Chooser()
                    else -> Refusal(refusal) {
                        dismiss()
                        container.appRouter.openSettings(SettingsRoute.assistant)
                    }
                }
            }
            LabScanStore.Step.processing -> LabScanProcessingView { state.server.cancel(state.scan) }
            LabScanStore.Step.review, LabScanStore.Step.saving -> LabScanReviewList(state.scan)
        }
    }
}

/** Where nothing can be read the sheet says why. The missing consent is given in the settings. */
@Composable
private fun Refusal(refusal: LabsOCRFailure, openSettings: () -> Unit) = HlStateFreeArea {
    HLEmptyState("doc.viewfinder", localizedString("labs.scan.choose.title"), Modifier.testTag("labs.scan.refusal"), localizedString(refusal.messageKey)) {
        if (refusal == LabsOCRFailure.consentRequired) {
            HLButton(localizedString("Settings"), Modifier.testTag("labs.scan.settings"), systemImage = "gearshape", variant = HLButton.Variant.secondary, action = openSettings)
        }
    }
}

@Composable
internal fun LabScanState.Chooser() {
    val context = LocalContext.current
    val resolver = context.contentResolver
    // The camera writes into a file of the app, gone once it was read.
    val photo = remember { File(context.cacheDir, "exports/scan/report.jpg") }
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken ->
        if (taken) {
            server.read(into = scan) {
                val page = LabServerScanFlow.page(resolver, Uri.fromFile(photo))
                photo.delete()
                listOfNotNull(page)
            }
        } else {
            // Some cameras write before they are asked to keep it.
            photo.delete()
        }
    }
    val library = rememberLauncherForActivityResult(PickMultipleVisualMedia(LabScanSheet.maxPages)) { uris ->
        if (uris.isNotEmpty()) server.read(into = scan) { uris.mapNotNull { LabServerScanFlow.page(resolver, it) } }
    }
    val files = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) server.readPDF(into = scan) { withContext(Dispatchers.IO) { tryOrNull { resolver.openInputStream(uri)?.use { it.readBytes().toByteString() } } } }
    }
    HLPage {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            Text(localizedString("labs.scan.choose.title"), font = Font.hlTitle3, foregroundStyle = HLText.primary)
            Text(localizedString("labs.ocr.choose.body"), HLTextRole.factLabel)
            Text(localizedString("labs.ocr.choose.toggleHint"), HLTextRole.factLabel)
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            if (remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }) {
                HLButton(localizedString("labs.scan.capture"), Modifier.fillMaxWidth().testTag("labs.scan.capture"), systemImage = "doc.viewfinder", variant = HLButton.Variant.primary) {
                    photo.parentFile?.mkdirs()
                    try {
                        camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", photo))
                    } catch (_: ActivityNotFoundException) {
                        scan.report(LabScanStore.Failure.Camera)
                    }
                }
            }
            HLButton(localizedString("labs.scan.library"), Modifier.fillMaxWidth().testTag("labs.scan.library"), systemImage = "photo.on.rectangle", variant = HLButton.Variant.secondary) {
                library.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }
            if (server.acceptsPDF) {
                HLButton(localizedString("labs.ocr.choose.pdf"), Modifier.fillMaxWidth().testTag("labs.ocr.choose.pdf"), systemImage = "doc", variant = HLButton.Variant.secondary) {
                    files.launch(arrayOf("application/pdf"))
                }
            }
        }
        scan.failure?.let { failure ->
            Column(Modifier.fillMaxWidth().testTag("labs.scan.failure"), Arrangement.spacedBy(HLSpace.xs)) {
                Text(localizedString("labs.scan.error.title"), HLTextRole.objectName)
                HLFormErrorText(localizedString(failure.messageKey))
            }
        }
    }
}

object LabScanSheet {
    const val maxPages = 4
}

// omitted: DocumentScannerView, VNDocumentCameraViewController: the camera of the phone takes the photo; a scanner that finds the edges comes with the Play services alone
// omitted: labs_scan_choose_body, labs_scan_error_platform: the promise that a photo stays on the phone, which the phone itself would have to read
// inlined: prepareServerRead, serverReadOffered, usesServerRead: LabScanState
// inlined: handlePhotos, handlePDF, ingest: the three launchers of Chooser
// inlined: fullScreenCover: the camera and the photo picker are activities of the system
// omitted: LabServerReadToggle: only the server reads here
