package dev.healthlog.android.screens.medications

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.FileProvider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.MedicationIngredientsRepository
import dev.healthlog.android.repositories.SupplementLabelReadFailure
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object SupplementLabelCapture {
    /** The picture of the camera, in the one folder of the cache another app may be handed. */
    internal fun photoFile(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }.resolve("label.jpg")

    /** A JPEG of the picture that fits, made away from the main thread; the shot itself is gone afterwards. */
    internal suspend fun jpeg(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        try {
            val bytes = tryOrNull { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: throw SupplementLabelReadFailure.unreadable
            MedicationIngredientsRepository.labelJPEG(bytes)
        } finally {
            photoFile(context).delete()
        }
    }
}

/**
 * The label of a supplement, photographed or picked, read by the server into
 * rows of the form. The picker of the system and the camera app take the
 * picture, so the app asks for no permission.
 */
@Composable
fun SupplementLabelCapture(model: MedicationCompositionEditorModel) {
    val context = LocalContext.current
    val photo = remember { FileProvider.getUriForFile(context, "${context.packageName}.files", SupplementLabelCapture.photoFile(context)) }
    val read = { uri: Uri -> model.readLabel { SupplementLabelCapture.jpeg(context, uri) } }
    val library = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) read(uri) }
    val camera = rememberLauncherForActivityResult(TakePicture()) { taken -> if (taken) read(photo) }
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    Section(
        header = { HLSectionHeader(localizedString("medications.composition.label.title")) },
        footer = { Text(localizedString("medications.composition.label.footer"), font = Font.hlCaption) },
    ) {
        if (model.isReading) {
            HLInlineProgress(localizedString("medications.composition.label.reading"))
            HLTextLink(localizedString("medications.composition.label.cancel"), Modifier.testTag("medications.composition.label.cancel")) { model.cancelRead() }
        } else {
            HLSettingsActionRow(
                localizedString("medications.composition.label.choosePhoto"), HLSettingsActionRow.Presents.sheet,
                Modifier.testTag("medications.composition.label.library"), icon = "photo.on.rectangle", enabled = !model.isBusy,
            ) { library.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            if (hasCamera) {
                HLSettingsActionRow(
                    localizedString("medications.composition.label.camera"), HLSettingsActionRow.Presents.push,
                    Modifier.testTag("medications.composition.label.camera"), icon = "camera", enabled = !model.isBusy,
                ) {
                    try {
                        camera.launch(photo)
                    } catch (_: ActivityNotFoundException) {
                        model.reportLocal(SupplementLabelReadFailure.unreadable)
                    }
                }
            }
        }
        model.labelError?.let { HLFormErrorText(it, Modifier.testTag("medications.composition.label.error"), Font.hlCaption) }
    }
}

// omitted: SupplementLabelCameraPage: the camera app of the phone takes the picture and gives it back
// inlined: HLRowLayout, HLSettingsIconChip: HLSettingsActionRow draws the same row
