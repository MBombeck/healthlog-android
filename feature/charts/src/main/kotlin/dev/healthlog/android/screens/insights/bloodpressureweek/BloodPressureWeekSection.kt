package dev.healthlog.android.screens.insights.bloodpressureweek

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.foregroundStyle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BloodPressureWeek
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.BloodPressureWeekServing
import dev.healthlog.android.repositories.completed
import dev.healthlog.android.screens.insights.InsightsForegroundReload
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.timeIntervalSince
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The week on the page of the blood pressure: its card and the ways to the readings and to the report. */
@Composable
internal fun BloodPressureWeekSection(model: BloodPressureWeekModel, units: UnitPreferences, onCapture: (() -> Unit)?, openReport: (() -> Unit)?) {
    val week = model.week ?: return
    val path = LocalNavigationPath.current
    Column(Modifier.testTag("bpWeek.section").semantics { isTraversalGroup = true }, verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        // The header keeps its room above and below in this stack of the page's gap.
        HlContainerGap(HLLayout.cardGap) {
            HLSectionHeader(localizedString("bpWeek.title"), rank = HLSectionRank.area) {
                BloodPressureWeekWording.position(week)?.let { Text(it, font = HLTextRole.note.font.monospacedDigit(), foregroundStyle = HLTextRole.note.color) }
            }
            BloodPressureWeekCard(week, units, onCapture)
            if (week.hasReadings) HLLinkButton(localizedString("bpWeek.readings"), Modifier.testTag("bpWeek.readings")) {
                path?.add(PushedPage { BloodPressureWeekReadingsPage(week, units, onBack = LocalDismiss.current) })
            }
            if (week.status == BloodPressureWeek.Status.completed && openReport != null) {
                HLLinkButton(localizedString("Doctor report"), Modifier.testTag("bpWeek.report"), action = openReport)
            }
        }
    }
}

/** The way into a week and out of it, in the row of the week under "Advanced". */
@Composable
internal fun BloodPressureWeekOption(model: BloodPressureWeekModel, service: BloodPressureWeekServing) {
    var isStarting by remember { mutableStateOf(false) }
    var asksToEnd by remember { mutableStateOf(false) }
    HLLinkButton(
        localizedString(if (model.canStart) "bpWeek.start" else "bpWeek.end"),
        Modifier.testTag(if (model.canStart) "bpWeek.option.start" else "bpWeek.option.end"),
        enabled = !model.isChanging,
    ) { if (model.canStart) isStarting = true else asksToEnd = true }
    Sheet(isStarting, { isStarting = false }) {
        BloodPressureWeekStartSheet { start, key -> model.start(start, idempotencyKey = key, with = service) }
    }
    HlConfirmDestructive(
        localizedString("bpWeek.end.title"),
        isPresented = asksToEnd,
        onDismiss = { asksToEnd = false },
        confirm = localizedString("bpWeek.end"),
        message = localizedString("bpWeek.end.message"),
        confirmIdentifier = "bpWeek.end.confirm",
    ) { Task { model.end(with = service) } }
}

/** Reads the week: when the page appears, after a new reading, with the app back in front, and once the time for a second reading has passed. */
@Composable
internal fun BloodPressureWeekLoad(isOpen: Boolean, model: BloodPressureWeekModel, readings: Long, freshness: LoadFreshness, load: suspend () -> Boolean) {
    HlFreshTask(isOpen to (if (isOpen) readings else 0L), freshness) { load() }
    InsightsForegroundReload { if (isOpen) load() }
    val step = model.week?.nextStep
    LaunchedEffect(step) {
        val until = step?.until ?: return@LaunchedEffect
        if (!isOpen) return@LaunchedEffect
        delay(maxOf(until.timeIntervalSince(HLClock.now()), 0.0).seconds + 1.seconds)
        load()
    }
}
// inlined: BloodPressureWeekLoad.readings, Key: the count of the settled writes, which moves with every saved reading
// inlined: isCapturing, reload: the form is the one of the shell; its write asks for the week again
// inlined: bloodPressureWeekOpen, mayChangeBloodPressureWeek, mayLogBloodPressure, activeRecordAccess, loadBloodPressureWeek: InsightsMetricScreen+BloodPressureWeek.kt
// inlined: mayChange, mayLog: InsightsMetricScreen+BloodPressureWeek.kt asks the gate
// inlined: UnifiedSharingScreen: openReport of InsightsMetricRoutes
// inlined: MeasureSheetView, sheet 1 of 2: logReading of InsightsMetricRoutes
