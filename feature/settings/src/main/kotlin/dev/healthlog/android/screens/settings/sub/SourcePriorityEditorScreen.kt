package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.ButtonRole
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLReorderableRows
import dev.healthlog.android.designsystem.HLRowConfiguration
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlConfirmDestructive
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.SourcePriorityRow
import dev.healthlog.android.stores.SourcePriorityStore
import dev.healthlog.android.util.Task

/** The order of the sources for each metric, by dragging. A drop is kept at once and goes back when the server refuses. */
@Composable
fun SourcePriorityEditorScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.sourcePriorityStore
    val haptics = LocalHapticFeedback.current
    var showResetConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (store.ladder == null) store.load() }

    fun keep(change: suspend SourcePriorityStore.() -> Boolean) {
        Task { if (store.change()) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    }

    val reset = localizedString("Reset to default")
    val more = HLTabHeaderAction.more(localizedString("More actions")) {
        Button(reset, "arrow.uturn.backward", role = ButtonRole.destructive, enabled = !store.isSaving) { showResetConfirm = true }
    }
    HLNavigationPage(onBack, title = localizedString("Source priority"), actions = HLTabHeaderActions(more), trailing = { if (store.isSaving) Saving() }) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.refresh() } }) {
            if (store.isLoading && store.ladder == null) {
                HLLazyPage { item { CenteredProgress() } }
            } else {
                val list = rememberLazyListState()
                HLLazyPage(state = list, spacing = HLLayout.cardGap) {
                    items(store.metricEntries, key = { it.metricKey }) { row ->
                        MetricSection(row, list) { order ->
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            keep { updateLadder(forMetric = row.metricKey, to = order) }
                        }
                    }
                }
            }
        }
    }
    HlConfirmDestructive(
        localizedString("Reset to defaults?"), showResetConfirm, { showResetConfirm = false }, confirm = localizedString("Reset"),
        message = localizedString("Every metric returns to its recommended default order."),
    ) { keep { resetToDefaults() } }
}

@Composable
private fun Saving() {
    val spoken = localizedString("Saving")
    ProgressView(Modifier.semantics { contentDescription = spoken }, ControlSize.small)
}

@Composable
private fun MetricSection(row: SourcePriorityRow, list: LazyListState, onMove: (List<String>) -> Unit) = Column(Modifier.widthIn(max = HLLayout.readableWidth)) {
    HLSectionHeader(localizedString(row.label))
    val augmented = remember(row.sources) { augmentedSources(row.sources) }
    HLReorderableRows(augmented, key = { it }, onMove = onMove, scroll = list) { rank, source, handle ->
        val spoken = localizedString("Rank %lld: %@", rank, SourcePriorityRow.localizedLabel(forSource = source))
        HLRowLayout(
            SourcePriorityRow.localizedLabel(forSource = source), Modifier.clearAndSetSemantics { contentDescription = spoken },
            subtitle = if (source in row.sources) null else localizedString("No values from this source yet"), indicator = HLRowIndicator.Hidden,
            configuration = HLRowConfiguration.standard.copy(stacking = HLRowConfiguration.Stacking.never),
            leading = {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    RankText(rank)
                    HLRowGlyph(SourcePriorityRow.iconName(forSource = source))
                }
            },
            trailing = handle,
        )
    }
}

/** What the server orders, then the sources it knows and has no value from. */
internal fun augmentedSources(wire: List<String>, offered: List<String> = SourcePriorityStore.offeredSourceTokens()): List<String> {
    val seen = wire.mapTo(mutableSetOf()) { it.uppercase() }
    return wire + offered.filter { seen.add(it.uppercase()) }
}

// inlined: editorList, metricSection, editorRow, handleMove, bumpSaveTick, sourceIcon, ProgressView: the parts above
// inlined: HLInlineProgress: a small ProgressView, which can be named
// inlined: t_cancel_1976, ErrorBanner: HlConfirmDestructive and HlErrorBannerOverlay bring them
// omitted: accessibilityHint, t_press_and_drag_to_reorder_d0dd: a hint for a gesture a screen reader does not have; the row offers "move up" and "move down" instead
// omitted: editMode, onMove: HLReorderableRows is always in the mode for ordering, as iOS sets it
