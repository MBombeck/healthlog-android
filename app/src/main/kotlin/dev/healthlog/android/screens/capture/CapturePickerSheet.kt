package dev.healthlog.android.screens.capture

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheet
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.ScrollView
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pageInsets
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.util.RawRepresentable
import kotlinx.coroutines.launch

object CapturePickerSheet {
    /** What can be entered. [titleKey] and [subtitleKey] are keys of the catalogue. */
    enum class CaptureAction(override val rawValue: String, val titleKey: String, val subtitleKey: String, val systemImage: String) : RawRepresentable {
        measurement("measurement", "capture.picker.measurement.title", "capture.picker.measurement.subtitle", "list.bullet.rectangle"),
        medication("medication", "capture.picker.medication.title", "capture.picker.medication.subtitle", "pills.fill"),
        mood("mood", "capture.picker.mood.title", "capture.picker.mood.subtitle", "face.smiling"),
        symptom("symptom", "symptoms.add", "capture.picker.symptom.subtitle", "heart.text.square"),

        /** Only for whom the cycle is meant. */
        cycle("cycle", "capture.picker.cycle.title", "capture.picker.cycle.subtitle", "drop.fill"),
        ;

        val accessibilityIdentifier: String
            get() = "capture.picker.row.$rawValue"
    }

    /** It is only a choice: a swipe down leaves it. */
    const val showsCloseButton = false
    val navigationChromeHeight: Dp = HLSheet.barAllowance

    fun estimatedContentHeight(rowCount: Int): Dp =
        HLLayout.pageTop + (HLLayout.rowPitch + HLSpace.md) * maxOf(rowCount, 1) + HLLayout.pageInsets.calculateBottomPadding()

    fun visibleActions(showsCycleRow: Boolean, showsSymptomRow: Boolean, showsMedicationRow: Boolean = true, showsMoodRow: Boolean = true): List<CaptureAction> =
        CaptureAction.entries.filter { action ->
            when (action) {
                CaptureAction.measurement -> true
                CaptureAction.medication -> showsMedicationRow
                CaptureAction.mood -> showsMoodRow
                CaptureAction.symptom -> showsSymptomRow
                CaptureAction.cycle -> showsCycleRow
            }
        }
}

/** The sheet behind the tab "Log": as high as its rows. [leavesApp] says which of them open in the browser. */
@Composable
fun CapturePickerSheet(
    showsCycleRow: Boolean,
    showsSymptomRow: Boolean,
    showsMedicationRow: Boolean,
    showsMoodRow: Boolean,
    leavesApp: (CapturePickerSheet.CaptureAction) -> Boolean,
    onSelect: (CapturePickerSheet.CaptureAction) -> Unit,
) {
    val actions = CapturePickerSheet.visibleActions(showsCycleRow, showsSymptomRow, showsMedicationRow, showsMoodRow)
    var measuredContentHeight by remember { mutableStateOf(0.dp) }
    val content = if (measuredContentHeight > 0.dp) measuredContentHeight else CapturePickerSheet.estimatedContentHeight(actions.size)
    val density = LocalDensity.current
    HLSheetScaffold(
        localizedString("capture.picker.title"),
        size = HLSheetSize.Fitted(content + CapturePickerSheet.navigationChromeHeight),
        showsCloseButton = CapturePickerSheet.showsCloseButton,
    ) {
        ScrollView {
            Column(Modifier.fillMaxWidth().onSizeChanged { measuredContentHeight = with(density) { it.height.toDp() } }.padding(HLLayout.pageInsets)) {
                HLCard(layout = HLCardLayout.rows) {
                    for (action in actions) CapturePickerRow(action, leavesApp(action)) { onSelect(action) }
                }
            }
        }
    }
}

/** A tap is felt, and the row hops. */
@Composable
private fun CapturePickerRow(action: CapturePickerSheet.CaptureAction, leavesApp: Boolean, onTap: () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    HLSettingsActionRow(
        localizedString(action.titleKey),
        if (leavesApp) HLSettingsActionRow.Presents.external else HLSettingsActionRow.Presents.create,
        Modifier.graphicsLayer { translationY = -hop.value * 6.dp.toPx() }.testTag(action.accessibilityIdentifier),
        icon = action.systemImage,
        subtitle = localizedString(action.subtitleKey),
    ) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        if (!reduceMotion) {
            scope.launch {
                hop.animateTo(1f, swiftUISpring(response = 0.15, dampingFraction = 1.0))
                hop.animateTo(0f, swiftUISpring(response = 0.3, dampingFraction = 0.6))
            }
        }
        onTap()
    }
}

// omitted: pulseTrigger, rowTapBeat, tappedAction, isTapped: each row runs its own hop
// omitted: onCancel: nothing was chosen, so nothing happens
// omitted: visibleActionsForTesting, measurementSymbol, id: read in place
