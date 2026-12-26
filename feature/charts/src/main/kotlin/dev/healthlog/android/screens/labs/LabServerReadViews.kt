package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** While the server reads. After a minute it says that this one takes longer. */
@Composable
fun LabScanProcessingView(onCancel: () -> Unit) {
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LabScanProcessingView.slowAfter)
        isSlow = true
    }
    HlStateFreeArea {
        Column(Modifier.padding(HLLayout.pageMargin), Arrangement.spacedBy(HLSpace.md), Alignment.CenterHorizontally) {
            ProgressView()
            Text(localizedString("labs.ocr.processing"), HLTextRole.factLabel, multilineTextAlignment = TextAlign.Center)
            if (isSlow) Text(localizedString("labs.ocr.processing.slow"), HLTextRole.rowSubtitle, multilineTextAlignment = TextAlign.Center)
            HLButton(localizedString("labs.ocr.cancel"), Modifier.testTag("labs.ocr.cancel"), variant = HLButton.Variant.secondary, action = onCancel)
        }
    }
}

object LabScanProcessingView {
    val slowAfter: Duration = 60.seconds
}

// omitted: LabServerReadToggle, labs_scan_processing: the choice between the phone and the server; here only the server reads
// omitted: flow, isServerRead: the switch between the phone and the server
