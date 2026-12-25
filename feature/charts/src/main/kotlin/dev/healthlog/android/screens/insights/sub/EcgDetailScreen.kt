package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.EcgDetailDTO
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.stores.EcgStore
import dev.healthlog.android.util.HLError

/** One recording: the result of the device, the curve and its facts. */
@Composable
fun EcgDetailScreen(recording: EcgRecordingDTO, store: EcgStore, onBack: () -> Unit) {
    var detail: EcgDetailDTO? by remember(recording.id) { mutableStateOf(null) }
    var isLoading by remember(recording.id) { mutableStateOf(true) }
    var loadFailed by remember(recording.id) { mutableStateOf(false) }
    suspend fun load() {
        if (detail != null) return
        isLoading = true
        try {
            detail = store.detail(recording.id)
            loadFailed = detail == null
        } catch (_: HLError) {
            loadFailed = true
        } finally {
            isLoading = false
        }
    }
    LaunchedEffect(recording.id) { load() }
    val title = localizedString("insights.ecg.title")
    val result = EcgPresentation.resultLabel(recording.verdict)
    HLNavigationPage(onBack, Modifier.testTag("insights.ecg.detail"), pushedHead = title) {
        HLPage {
            HLTabHeader(
                title, titleIdentifier = "insights.page.header.title.ecgDetail",
                actions = HLTabHeaderActions(HLTabHeaderAction.info(InsightsSpecialPageInfo.ecg(), identifier = "insights.ecg.detail.info")),
            )
            HLCard(modifier = Modifier.testTag("insights.ecg.detail.result")) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Text(result, HLTextRole.rowTitle)
                    EcgAttributionFooter()
                }
            }
            val samples = detail?.samples.orEmpty()
            when {
                samples.isNotEmpty() -> HLCard(modifier = Modifier.testTag("insights.ecg.detail.waveform")) {
                    EcgWaveformView(
                        samples,
                        localizedString(
                            "insights.ecg.waveform.a11y %@ %@ %@ %@", HLDateFormat.dateTime(recording.recordedAt), EcgPresentation.durationValue(recording.durationSeconds),
                            EcgPresentation.bpmValue(recording.averageHeartRate), result,
                        ),
                    )
                }
                isLoading -> HLCard(null) { HLBlockLoading(140.dp) }
                loadFailed -> HLCard(modifier = Modifier.testTag("insights.ecg.detail.waveformFailed")) {
                    HLBlockFailure(message = localizedString("insights.ecg.waveform.loadFailed")) { load() }
                }
            }
            HLCard(modifier = Modifier.testTag("insights.ecg.detail.meta")) {
                HLFactGroup {
                    HLFactRow(localizedString("insights.ecg.meta.recorded"), HLDateFormat.dateTime(recording.recordedAt))
                    HLFactRow(localizedString("insights.ecg.meta.duration"), EcgPresentation.durationValue(recording.durationSeconds))
                    HLFactRow(localizedString("insights.ecg.meta.lead"), EcgPresentation.leadValue(recording.lead))
                    HLFactRow(localizedString("insights.ecg.meta.averageHeartRate"), EcgPresentation.bpmValue(recording.averageHeartRate))
                    HLFactRow(localizedString("insights.ecg.meta.samplingRate"), EcgPresentation.hzValue(recording.samplingFrequency))
                }
            }
            if (EcgPresentation.showsClinicianNote(recording.verdict)) {
                HLCard(modifier = Modifier.testTag("insights.ecg.detail.clinicianNote")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        Image("stethoscope", Modifier.clearAndSetSemantics {}, HLTextRole.note.font, HLTextRole.note.color)
                        Text(localizedString("insights.ecg.clinicianNote"), HLTextRole.prose)
                    }
                }
            }
        }
    }
}
// inlined: resultLine, waveformSlot, waveformAccessibilityDescription, metadataGrid, clinicianNote, loadDetail: the page above
// inlined: hlPushedPageHead: HLNavigationPage
