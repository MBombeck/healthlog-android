package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTileActionItem
import dev.healthlog.android.designsystem.HLTileActionRow
import dev.healthlog.android.designsystem.HLTileActions
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MeasurementReminderRow
import dev.healthlog.android.models.MeasurementReminderSnooze
import dev.healthlog.android.stores.MeasurementReminderAction
import dev.healthlog.android.stores.MeasurementRemindersStore
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import java.time.Instant

object VorsorgeReminderLedgerActions {
    enum class Placement { tile, sheet }

    /** The server takes a day from tomorrow on. */
    fun firstSelectableDay(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Instant =
        calendar.dateByAddingDays(1, calendar.startOfDay(now))

    /** And none later than in five years. */
    fun lastSelectableDay(now: Instant = HLClock.now(), calendar: Calendar = Calendar.current): Instant =
        firstSelectableDay(now, calendar).atZone(calendar.timeZone).plusYears(5).toInstant()
}

/** "Skip" and "Later" of a check-up. An action the server refused for this one is not offered again. */
@Composable
fun VorsorgeReminderLedgerActions(
    row: MeasurementReminderRow,
    store: MeasurementRemindersStore,
    placement: VorsorgeReminderLedgerActions.Placement = VorsorgeReminderLedgerActions.Placement.sheet,
) {
    var isPicking by remember { mutableStateOf(false) }
    var day by remember { mutableStateOf(VorsorgeReminderLedgerActions.firstSelectableDay()) }
    val isBusy = store.pendingAction[row.id] != null
    val skips = store.supports(MeasurementReminderAction.skip, row.id)
    val snoozes = store.supports(MeasurementReminderAction.snooze, row.id)
    if (!skips && !snoozes) return
    val isTile = placement == VorsorgeReminderLedgerActions.Placement.tile
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        val skip = { Task { store.skip(row.id) }; Unit }
        val pick = { isPicking = !isPicking }
        if (isTile) {
            HLTileActions(
                listOfNotNull(
                    HLTileActionItem(localizedString("vorsorge.card.action.skip"), "forward.end", "vorsorge.card.action.skip", skip).takeIf { skips },
                    HLTileActionItem(localizedString("vorsorge.card.action.snooze"), "clock.badge", "vorsorge.card.action.snooze", pick).takeIf { snoozes },
                ),
                subject = VorsorgeCard.title(row),
                enabled = !isBusy,
            )
        } else {
            HLTileActionRow(spacing = HLSpace.sm) {
                if (skips) {
                    HLButton(localizedString("vorsorge.action.skip"), Modifier.testTag("vorsorge.detail.skip"), "forward.end", HLButton.Variant.secondary, enabled = !isBusy, action = skip)
                }
                if (snoozes) {
                    HLButton(localizedString("vorsorge.action.snooze"), Modifier.testTag("vorsorge.detail.snooze"), "clock.badge", HLButton.Variant.secondary, enabled = !isBusy, action = pick)
                }
            }
        }
        if (isPicking && snoozes) {
            DatePicker(
                day, { day = it }, Modifier.testTag("vorsorge.detail.snooze.day"), setOf(DatePickerComponent.date),
                earliest = VorsorgeReminderLedgerActions.firstSelectableDay(), latest = VorsorgeReminderLedgerActions.lastSelectableDay(),
            ) { HLRowTitle(localizedString("vorsorge.action.snooze.day")) }
            HLButton(
                localizedString("vorsorge.action.snooze.confirm"),
                Modifier.testTag(if (isTile) "vorsorge.card.action.snooze.confirm" else "vorsorge.detail.snooze.confirm"),
                variant = HLButton.Variant.secondary, enabled = !isBusy,
            ) {
                isPicking = false
                Task { store.snooze(row.id, until = MeasurementReminderSnooze.day(day, Calendar.current.timeZone)) }
            }
        }
    }
}

// inlined: selectableRange: firstSelectableDay, lastSelectableDay
// inlined: tileItems, skipButton, snoozeButton, snoozePicker, snoozeConfirmButton: VorsorgeReminderLedgerActions
// inlined: HLSpace.sm 2 of 3: HLTileActionRow has the gap
