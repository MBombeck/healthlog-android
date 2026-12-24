package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.DeviceRegion
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveStack
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLChip
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.fixedWidth
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.seizures.SeizureAlertThreshold
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * Pick the type, start, stop: one card for the moment of a seizure. The clock
 * counts, the rescue dose is stamped with one tap, and past the threshold of
 * the type its plan stands there with the number to call.
 */
@Composable
fun SeizureQuickLogCard(store: SeizuresStore, onAddDetails: (SeizureEventDTO) -> Unit, onLogPast: () -> Unit, onManageTypes: () -> Unit) {
    val now = everySecond(runs = store.timer?.isRunning == true)
    val timer = store.timer
    val elapsed = timer?.elapsed(at = now) ?: 0
    // The type of the timer, else the one that is picked.
    val runningType = store.diary?.type(id = timer?.typeProfileId ?: store.pickedTypeId)
    Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.md)) {
        TypeChips(store, onManageTypes)
        Clock(elapsed, startedAt = timer?.startedAt)
        Controls(store, runningType)
        if (SeizurePresentation.isOverThreshold(elapsed = elapsed, alert = runningType?.alert, isRunning = timer?.isRunning == true)) SeizureThresholdPanel(runningType)
        if (timer != null) store.lastError?.let { HLFormErrorText(it) }
        if (timer == null) store.lastRecorded?.let { RecordedLine(it, onAddDetails) }
        Text(safetyLine(), HLTextRole.footnote, Modifier.testTag("seizures.quick.safety"))
        FooterActions(store, onLogPast)
    }
}

/** `TimelineView(.periodic(from: .now, by: 1))` */
@Composable
private fun everySecond(runs: Boolean): Instant {
    var now by remember { mutableStateOf(HLClock.now()) }
    LaunchedEffect(runs) {
        now = HLClock.now()
        while (runs) {
            delay(1000)
            now = HLClock.now()
        }
    }
    return now
}

/** Of the country the phone is in. Asked once for each part that shows it, so the panel asks again when it comes up. */
@Composable
private fun rememberEmergencyNumber(): String? {
    val context = LocalContext.current
    return remember { SeizurePresentation.emergencyNumber(region = DeviceRegion.current(context)) }
}

/** With the number of the region where it is known. */
@Composable
private fun safetyLine(): String =
    rememberEmergencyNumber()?.let { localizedString("seizures.safety.timer %@", it) } ?: localizedString("seizures.safety.timerLocal")

@Composable
private fun TypeChips(store: SeizuresStore, onManageTypes: () -> Unit) {
    val types = store.types
    if (types.isEmpty()) {
        HLLinkButton(
            localizedString("seizures.types.newTitle"), Modifier.testTag("seizures.quick.addType"), systemImage = "plus", alignment = HLLinkButton.Alignment.leading,
            action = onManageTypes,
        )
        return
    }
    val group = localizedString("seizures.quick.typeGroup")
    HLFlowLayout(Modifier.semantics { contentDescription = group }) {
        for (type in types) {
            key(type.id) {
                HLChip(type.displayName, isSelected = (store.timer?.typeProfileId ?: store.pickedTypeId) == type.id, Modifier.testTag("seizures.quick.type")) {
                    store.pick(typeId = type.id)
                }
            }
        }
    }
}

@Composable
private fun Clock(elapsed: Int, startedAt: Instant?) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs), Alignment.CenterHorizontally) {
    val label = localizedString("seizures.quick.elapsedLabel")
    val spoken = "$label, ${SeizureDateFormat.clock(elapsed)}"
    Text(
        SeizureDateFormat.clock(elapsed), HLTextRole.heroValue,
        Modifier.testTag("seizures.quick.elapsed").clearAndSetSemantics { contentDescription = spoken },
    )
    if (startedAt != null) Text(localizedString("seizures.quick.startedAt %@", HLTimeFormat.time(startedAt, UserDefaults.standard)), HLTextRole.footnote)
}

@Composable
private fun Controls(store: SeizuresStore, runningType: SeizureTypeDTO?) {
    var isStopping by rememberPageStore("seizures.isStopping") { mutableStateOf(false) }

    fun stop() = Task {
        isStopping = true
        try {
            store.stopTimer()
        } finally {
            isStopping = false
        }
    }

    val timer = store.timer
    if (timer == null) {
        HLButton(localizedString("seizures.quick.start"), Modifier.testTag("seizures.quick.start"), systemImage = "play.fill") { store.startTimer() }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        // One that was stopped and not saved keeps its end; the button only sends the same seizure again.
        if (timer.isRunning) {
            HLButton(localizedString("seizures.quick.stop"), Modifier.testTag("seizures.quick.stop"), systemImage = "stop.fill", isLoading = isStopping) { stop() }
        } else {
            HLButton(localizedString("seizures.quick.saveAgain"), Modifier.testTag("seizures.quick.stop"), systemImage = "arrow.clockwise", isLoading = isStopping) { stop() }
        }
        val name = SeizurePresentation.rescueName(runningType)
        if (timer.isRunning && name != null) {
            val given = timer.rescue.size
            HLButton(
                if (given == 0) localizedString("seizures.quick.rescueGiven %@", name) else localizedString("seizures.quick.rescueGivenCount %lld", given),
                Modifier.testTag("seizures.quick.rescue"), systemImage = SeizureSymbols.rescue, variant = HLButton.Variant.secondary,
            ) { store.stampRescue() }
        }
    }
}

@Composable
private fun RecordedLine(recorded: SeizureEventDTO, onAddDetails: (SeizureEventDTO) -> Unit) {
    HLAdaptiveStack(spacing = HLSpace.sm) { row ->
        Text(localizedString("seizures.quick.recordedLine %@", SeizurePresentation.duration(recorded.durationSec)), HLTextRole.rowTitle, row?.run { Modifier.weight(1f) } ?: Modifier)
        HLButton(localizedString("seizures.quick.addDetails"), Modifier.fixedWidth().testTag("seizures.quick.addDetails"), variant = HLButton.Variant.secondary) { onAddDetails(recorded) }
    }
}

@Composable
private fun FooterActions(store: SeizuresStore, onLogPast: () -> Unit) {
    if (store.timer == null) {
        HLLinkButton(localizedString("seizures.quick.logPast"), Modifier.testTag("seizures.quick.logPast"), systemImage = "square.and.pencil", action = onLogPast)
        return
    }
    // Nothing that is stored goes, only the timer and its start.
    HLDeleteButton(
        HLDeleteButton.Form.page,
        HLDeleteAction.confirmed(
            title = localizedString("seizures.quick.discardTitle"), message = localizedString("seizures.quick.discardConfirm"),
            word = localizedString("seizures.quick.discard"), symbol = "xmark.circle",
        ) { store.discardTimer() },
        Modifier.testTag("seizures.quick.discard"),
        title = localizedString("seizures.quick.discard"),
    )
}

/** Past the threshold: why it stands here, the plan in its own words, and the number to call. */
@Composable
fun SeizureThresholdPanel(type: SeizureTypeDTO?) = Column(
    Modifier.fillMaxWidth().background(HLSurface.tertiary, RoundedRectangle(HLRadius.card)).padding(HLSpace.md).testTag("seizures.quick.threshold"),
    Arrangement.spacedBy(HLSpace.sm),
) {
    val uriHandler = LocalUriHandler.current
    // iOS puts the screen reader here. Android gives no app that power, so the line is read out at once.
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        Arrangement.spacedBy(HLSpace.sm),
        Alignment.CenterVertically,
    ) {
        Image("exclamationmark.triangle.fill", font = Font.hlBody, foregroundStyle = HLColor.statusWarn)
        Text(SeizurePresentation.thresholdLine(type?.alert ?: SeizureAlertThreshold.generic), HLTextRole.rowTitle)
    }
    val plan = type?.plan
    if (plan != null) {
        Text(plan, HLTextRole.prose, Modifier.testTag("seizures.quick.plan"))
    } else {
        Text(localizedString("seizures.quick.noPlan"), HLTextRole.prose)
    }
    val number = rememberEmergencyNumber()
    val url = number?.let(SeizurePresentation::callURL)
    if (number != null && url != null) {
        HLButton(
            localizedString("seizures.quick.call %@", number), Modifier.testTag("seizures.quick.call"), systemImage = "phone.fill", variant = HLButton.Variant.destructive,
        ) { uriHandler.openUri(url) }
    } else {
        Text(localizedString("seizures.quick.callLocal"), HLTextRole.rowTitle, Modifier.testTag("seizures.quick.callLocal"))
    }
    Text(localizedString("seizures.plan.webHint"), HLTextRole.footnote)
    HLSourcesLink(MedicalSourceTopic.Seizures)
}
// omitted: numericText: a second passes without an animation around it, so nothing rolls on iOS either
// inlined: HLButtonLabel: the look of HLButton
// inlined: HLSpace.md 2 of 3: the clock and its buttons stand in the column of the card, which has the same gap
