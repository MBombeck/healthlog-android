package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.EcgRecordingDTO
import dev.healthlog.android.stores.EcgStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.screens.insights.InsightsPageHead
import dev.healthlog.android.screens.insights.insightsInPager

/** The recordings of the heart rhythm a device stored, newest first. */
@Composable
fun InsightsEcgPage(store: EcgStore, open: (EcgRecordingDTO) -> Unit, onBack: (() -> Unit)? = null) {
    LaunchedEffect(Unit) { if (store.list == null) store.load() }
    val title = localizedString("insights.ecg.title")
    InsightsPageHead(onBack, head = { InsightsEcgPage.Header() }, pushedHead = title) {
        HlPullToRefresh({ store.refresh() }) {
            HLPage {
                if (!insightsInPager) InsightsEcgPage.Header()
                HLStateContainer(
                    InsightsEcgPage.phase(store),
                    skeleton = { HLSkeleton(HLSkeleton.Shape.rect, Modifier.fillMaxWidth(), height = 120.dp, cornerRadius = HLRadius.card) },
                    empty = { HLEmptyState("waveform.path.ecg", localizedString("insights.ecg.empty.title"), Modifier.testTag("insights.ecg.empty")) },
                ) {
                    HLCard(null, Modifier.testTag("insights.ecg.list"), layout = HLCardLayout.rows) {
                        for (recording in store.recordings) {
                            val row = Modifier.testTag("insights.ecg.row.${recording.id}")
                            if (EcgPresentation.isOpenable(recording)) {
                                HLRowButton({ open(recording) }, row) { EcgRecordingRow(recording, HLRowAccessory.Chevron) }
                            } else {
                                EcgRecordingRow(recording, HLRowAccessory.None, row)
                            }
                        }
                        Box(Modifier.padding(vertical = HLSpace.sm)) { EcgAttributionFooter() }
                    }
                    if (store.loadFailed) HLBlockFailure(message = localizedString("insights.ecg.loadError")) { store.refresh() }
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }
}

object InsightsEcgPage {
    fun phase(store: EcgStore): HLLoadPhase = when {
        store.hasRecordings -> HLLoadPhase.Loaded
        store.list == null && store.isLoading -> HLLoadPhase.Loading
        store.list == null && store.loadFailed -> HLLoadPhase.Error { store.refresh() }
        store.list == null -> HLLoadPhase.Loading
        else -> HLLoadPhase.Empty
    }

    @Composable
    internal fun Header() = HLTabHeader(
        localizedString("insights.ecg.title"), titleIdentifier = "insights.page.header.title.ecg",
        actions = HLTabHeaderActions(HLTabHeaderAction.info(InsightsSpecialPageInfo.ecg(), identifier = "insights.ecg.info")),
    )
}

@Composable
private fun EcgRecordingRow(recording: EcgRecordingDTO, accessory: HLRowAccessory, modifier: Modifier = Modifier) = HLRow(
    HLDateFormat.dateTime(recording.recordedAt),
    modifier,
    detail = EcgPresentation.resultLabel(recording.verdict),
    value = recording.averageHeartRate?.let { EcgPresentation.bpmValue(it) },
    accessory = accessory,
)

/** Whose result it is, and what it rests on. */
@Composable
fun EcgAttributionFooter() = Column {
    Text(localizedString("insights.ecg.disclaimer"), HLTextRole.rowSubtitle, Modifier.fillMaxWidth().testTag("insights.ecg.disclaimer"))
    HLSourcesLink(MedicalSourceTopic.EcgRhythm)
}
// inlined: recordingsList, row, pageHeader, content, emptyState: InsightsEcgPage above
// omitted: uploadOffNote, importSteps, pathStep, showsImportSteps, requestAppleHealthImport, requestAppleHealthSettings: Apple Health sends the recordings; an Android phone has none to send, so the empty page says only that there are none
// omitted: insights_ecg_empty_body, insights_ecg_empty_cta, insights_ecg_empty_uploadoff, insights_ecg_empty_uploadoffcta, insights_ecg_empty_pathtitle, insights_ecg_empty_pathstep1, insights_ecg_empty_pathstep2, insights_ecg_empty_pathstep3: see above
// inlined: EcgDetailScreen: InsightsPageRoute.EcgRecording
// inlined: hlRowLink: HLRowButton
// omitted: HLButton, HLLayout.buttonGap 0 of 1, insights.ecg.empty.importCta: Health Connect has no recordings of the heart and no archive to import
