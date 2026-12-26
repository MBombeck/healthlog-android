package dev.healthlog.android.screens.onboarding

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonRow
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import java.nio.ByteBuffer
import java.util.concurrent.Executors

object ServerLinkIntake {
    const val toggleIdentifier = "onboarding.serverurl.link"
    const val pasteIdentifier = "onboarding.serverurl.link.paste"
    const val scanIdentifier = "onboarding.serverurl.link.scan"

    /** The words on the clipboard. Android shows by itself that an app has read it. */
    fun clipboardText(context: Context): String? =
        context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.ifBlank { null }

    /** The text of a QR code in a picture of the camera, whose first plane is its brightness. Null while there is none. */
    fun code(luminance: ByteArray, rowStride: Int, width: Int, height: Int): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(luminance, rowStride, height, 0, 0, width, height, false)))).text?.ifEmpty { null }
    } catch (_: NotFoundException) {
        null
    } catch (_: ReaderException) {
        // Cut off or blurred: the next picture is a new try.
        null
    }
}

/**
 * The way around typing the server address: one text link that unfolds the
 * paste button and the QR scanner, like "Advanced" beside it. The scan stays on
 * the device. Both hand over the raw text; `ServerLink` decides what it is.
 */
@Composable
fun ServerLinkIntake(onText: (String) -> Unit) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    val context = LocalContext.current
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var showsScanner by rememberSaveable { mutableStateOf(false) }
    HLLinkButton(localizedString("onboarding.serverurl.link.toggle"), Modifier.testTag(ServerLinkIntake.toggleIdentifier), isExpanded = isExpanded) { isExpanded = !isExpanded }
    fun <T> easing(): FiniteAnimationSpec<T> = tween(250, easing = EaseInOut)
    AnimatedVisibility(
        isExpanded,
        enter = fadeIn(hlAnimation(easing())) + expandVertically(hlAnimation(easing()), Alignment.Top),
        exit = fadeOut(hlAnimation(easing())) + shrinkVertically(hlAnimation(easing()), Alignment.Top),
    ) {
        HLButtonRow(Modifier.padding(top = HLSpace.sm)) {
            // The word of the system, as on the button iOS puts here.
            HLButton(stringResource(android.R.string.paste), Modifier.testTag(ServerLinkIntake.pasteIdentifier), systemImage = "doc.on.clipboard", variant = HLButton.Variant.secondary) {
                ServerLinkIntake.clipboardText(context)?.let(onText)
            }
            if (remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }) {
                HLButton(
                    localizedString("onboarding.serverurl.link.scan"), Modifier.testTag(ServerLinkIntake.scanIdentifier), systemImage = "qrcode.viewfinder",
                    variant = HLButton.Variant.secondary,
                ) { showsScanner = true }
            }
        }
    }
    Sheet(showsScanner, { showsScanner = false }) {
        ServerQRScanSheet {
            showsScanner = false
            onText(it)
        }
    }
}

/** The scanner in a sheet. Asks for the camera first; a refusal shows the way to the settings instead of a black picture. */
@Composable
private fun ServerQRScanSheet(onCode: (String) -> Unit) {
    val context = LocalContext.current
    // Null while Android asks.
    var cameraAllowed by remember { mutableStateOf(true.takeIf { context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }) }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { cameraAllowed = it }
    LaunchedEffect(Unit) { if (cameraAllowed == null) ask.launch(Manifest.permission.CAMERA) }
    HLSheetScaffold(localizedString("onboarding.serverurl.link.scan")) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            when (cameraAllowed) {
                true -> QRCodeScannerView(onCode, onError = { cameraAllowed = false })
                false -> CameraRefused()
                null -> ProgressView()
            }
        }
    }
}

/** No camera without the word of the person. The address can still be typed or pasted. */
@Composable
internal fun CameraRefused() {
    val context = LocalContext.current
    HLEmptyState("camera", localizedString("onboarding.serverurl.link.camera.title"), message = localizedString("onboarding.serverurl.link.camera.body")) {
        HLButton(localizedString("onboarding.permission.openSettings"), variant = HLButton.Variant.secondary) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
}

/** The live picture. Reports the first code and stops. Nothing is recorded and nothing leaves the device. */
@Composable
private fun QRCodeScannerView(onCode: (String) -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val report by rememberUpdatedState(onCode)
    val fail by rememberUpdatedState(onError)
    val controller = remember { LifecycleCameraController(context) }
    DisposableEffect(owner) {
        val reader = Executors.newSingleThreadExecutor()
        controller.cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(reader) { image ->
            val text = image.use { ServerLinkIntake.code(it.planes[0].buffer.bytes(), it.planes[0].rowStride, it.width, it.height) } ?: return@setImageAnalysisAnalyzer
            controller.clearImageAnalysisAnalyzer()
            context.mainExecutor.execute { report(text) }
        }
        try {
            controller.bindToLifecycle(owner)
            // Taken away by the owner of the phone, or broken: the page says so.
            controller.initializationFuture.addListener({ if (runCatching { controller.initializationFuture.get() }.isFailure) fail() }, context.mainExecutor)
        } catch (_: IllegalStateException) {
            fail()
        }
        onDispose {
            controller.unbind()
            reader.shutdown()
        }
    }
    AndroidView({ PreviewView(it).apply { this.controller = controller } }, Modifier.fillMaxSize())
}

private fun ByteBuffer.bytes(): ByteArray = ByteArray(remaining()).also { get(it) }

// inlined: pasteAction: ServerLinkIntake.clipboardText
// inlined: isSupported: FEATURE_CAMERA of the package manager
// inlined: Coordinator, fail, dismantleUIViewController: the effect of the scanner
// omitted: dataScanner, isFinished, makeCoordinator, makeUIViewController, updateUIViewController: the wrapper UIKit asks for around its scanner
// inlined: HLHitTarget.minimum 0 of 1: HLButton
