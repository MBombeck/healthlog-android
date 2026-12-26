package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

object PinToHomeContextMenu {
    /** The row that owns the place, and the one of the kind shown in it where that is another. */
    fun widgetIds(kind: MetricKind, shownKind: MetricKind): List<String> {
        val widgetId = DashboardWidgetId.id(forMetricKind = kind) ?: return emptyList()
        val shownId = if (shownKind == kind) null else DashboardWidgetId.id(forMetricKind = shownKind)
        return listOfNotNull(widgetId, shownId)
    }
}

/** The menu of a tile: onto the start page, off it, and the pin that keeps it in the row. Held, or as an action of TalkBack. */
@Composable
fun PinToHomeContextMenu(
    kind: MetricKind,
    layoutStore: DashboardLayoutStore,
    undoCoordinator: UndoCoordinator,
    modifier: Modifier = Modifier,
    shownKind: MetricKind = kind,
    offersRowPin: Boolean = false,
    content: @Composable () -> Unit,
) {
    val widgetIds = PinToHomeContextMenu.widgetIds(kind = kind, shownKind = shownKind)
    val haptics = LocalHapticFeedback.current
    val answer = { saved: Boolean -> haptics.performHapticFeedback(if (saved) HapticFeedbackType.Confirm else HapticFeedbackType.Reject) }
    ContextMenu(
        menu = {
            // The entries are read for TalkBack as well, also where the menu is off: a kind without a place on the start page has none.
            val owner = widgetIds.firstOrNull() ?: return@ContextMenu
            if (offersRowPin) {
                val rowPinned = layoutStore.isRowPinned(forId = owner)
                Button(localized("Always in the row"), systemImage = "pin", isSelected = rowPinned) {
                    Task { answer(layoutStore.setRowPinned(forId = owner, pinned = !rowPinned)) }
                }
            }
            val isPinned = layoutStore.isPinned(forId = owner)
            Button(localized(if (isPinned) "Remove from Home" else "Add to Home"), systemImage = if (isPinned) "rectangle.badge.minus" else "rectangle.badge.plus") {
                val pinned = !isPinned
                val message = localized(if (pinned) "%@ added to Home" else "%@ removed from Home", shownKind.descriptor.title)
                Task {
                    val saved = layoutStore.setPinned(forIds = widgetIds, pinned = pinned)
                    answer(saved)
                    if (saved) undoCoordinator.enqueue(message) { layoutStore.setPinned(forIds = widgetIds, pinned = !pinned) }
                }
            }
        },
        modifier = modifier,
        isEnabled = widgetIds.isNotEmpty(),
        content = content,
    )
}
// inlined: PinToHomeButton, RowPinToggle, pin: entries of the menu
// omitted: pinToHomeContextMenu: the composable wraps its content
// inlined: container: layoutStore and undoCoordinator are handed over
// inlined: haptic 1 of 3: one answer for both entries, yes or no
