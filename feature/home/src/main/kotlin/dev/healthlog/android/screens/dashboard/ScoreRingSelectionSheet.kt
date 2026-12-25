package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLReorderableRows
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.HeroRingChoice
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.stores.DailyDigestStore
import dev.healthlog.android.stores.DashboardLayoutStore
import dev.healthlog.android.util.Task

/** What the sheet edits on a server with the choice of the rings: those chosen, those on offer, and how a choice is saved. */
class HeroRingsEdit(val chosen: List<HeroRingID>, val offered: List<HeroRingID>, val onSave: (List<HeroRingID>) -> Unit) {
    companion object {
        /** Null on a server without the key: then the sheet is the picker of up to three. A save writes the layout and reads the morning again, so the row shows what the server resolved. */
        fun current(layoutStore: DashboardLayoutStore, digestStore: DailyDigestStore?, featureKeys: String? = ServerFeatureKeys.storedValue()): HeroRingsEdit? {
            if (!HeroRingChoice.isOpen(featureKeys)) return null
            val resolved = digestStore?.morning?.heroRings
            val chosen = HeroRingChoice.chosen(resolved = resolved?.chosenRings, storedOrder = layoutStore.storedHeroRingOrder)
            return HeroRingsEdit(chosen, HeroRingChoice.offered(choices = resolved?.choiceRings, chosen = chosen)) { next ->
                Task {
                    layoutStore.setHeroRings(next)
                    digestStore?.refresh()
                }
            }
        }
    }
}

/**
 * Which scores stand as rings. With [heroRings] the row of the start page:
 * the chosen ones in their order, each with a switch and a handle, then the
 * others. Without it up to three for the insights.
 */
@Composable
fun ScoreRingSelectionSheet(
    initialSelection: List<ScoreRingID>,
    initialOrder: List<HeroRingID> = emptyList(),
    heroRings: HeroRingsEdit? = null,
    onSave: (List<ScoreRingID>, List<HeroRingID>) -> Unit,
) {
    if (heroRings != null) return HeroRingsEditor(heroRings)
    var selection by remember { mutableStateOf(initialSelection) }
    // Kept in step with the selection, so a ring that was let go never stays in the stored order.
    var order by remember { mutableStateOf(HeroRingID.resolved(order = initialOrder.ifEmpty { null }, selected = initialSelection)) }
    HLSheetScaffold(
        localizedString("Score rings"),
        size = HLSheetSize.Standard,
        action = HLSheetAction.save { onSave(selection, order); true },
        isDirty = selection != initialSelection,
    ) {
        HLPage {
            Text(localizedString("Pick up to %lld scores to feature in Insights.", ScoreRingID.maxSelected), HLTextRole.factLabel)
            HLCard(layout = HLCardLayout.rows) {
                for (id in ScoreRingID.entries) {
                    val isSelected = id in selection
                    // At the limit one has to go before another can come.
                    val isDisabled = !isSelected && selection.size >= ScoreRingID.maxSelected
                    HLChoiceRow(
                        title = id.label,
                        detail = localizedString(ScoreRingSelectionSheet.description(id)),
                        modifier = Modifier.alpha(if (isDisabled) 0.55f else 1f)
                            .tapHint(localizedString(if (isDisabled) "Deselect a score first" else "Double-tap to toggle")),
                        isSelected = isSelected,
                        mode = HLChoiceRow.Mode.multiple,
                        enabled = !isDisabled,
                    ) {
                        selection = if (isSelected) selection - id else selection + id
                        order = HeroRingID.resolved(order = order, selected = selection)
                    }
                }
            }
        }
    }
}

object ScoreRingSelectionSheet {
    /** The key of the line that says what a ring needs. */
    internal fun description(id: ScoreRingID): String = when (id) {
        ScoreRingID.readiness -> "Your daily readiness blend."
        ScoreRingID.recovery -> "Overnight recovery from your wearable."
        ScoreRingID.sleepScore -> "Last night's sleep quality."
        ScoreRingID.medCompliance -> "Today's medication doses taken."
    }
}

@Composable
private fun HeroRingsEditor(edit: HeroRingsEdit) {
    var chosen by remember { mutableStateOf(edit.chosen) }
    val scroll = rememberScrollState()
    val row = @Composable { ring: HeroRingID, modifier: Modifier ->
        HLSettingsToggleRow(
            title = ring.label,
            description = null,
            isOn = ring in chosen,
            onChange = { chosen = HeroRingChoice.toggling(ring, `in` = chosen, maximum = HeroRingChoice.maximum(heroRingsOpen = true, offered = edit.offered)) },
            modifier = modifier,
            // The last one stays: the row always shows at least one.
            isEnabled = !(ring in chosen && chosen.size == 1),
            accessibilityID = "settings.dashboard.heroRings.${ring.rawValue}",
        )
    }
    HLSheetScaffold(
        localizedString("Score rings"),
        size = HLSheetSize.Standard,
        action = HLSheetAction.save { edit.onSave(chosen); true },
        isDirty = chosen != edit.chosen,
    ) {
        HLForm(Modifier.testTag("settings.dashboard.heroRings.list"), scroll) {
            // The rows bring the surface of a section themselves.
            Column {
                HLSectionHeader(localizedString("settings.dashboard.heroRings.onHome"))
                HLReorderableRows(chosen, key = { it }, onMove = { chosen = it }, scroll = scroll) { _, ring, handle ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HLRowMetrics.gap)) {
                        row(ring, Modifier.weight(1f))
                        handle()
                    }
                }
            }
            val leftOut = edit.offered.filter { it !in chosen }
            if (leftOut.isNotEmpty()) {
                Section(header = { HLSectionHeader(localizedString("Hidden")) }) {
                    for (ring in leftOut) row(ring, Modifier)
                }
            }
        }
    }
}
// inlined: capped, row, toggle, isAtCap, leftOut, maximum, title: inside the sheet and HeroRingsEditor; the names are HeroRingID.label
// inlined: t_health_score_cda9, t_sleep_score_42b6, t_readiness_d53d, t_recovery_48f6, t_medication_00c9, t_cycle_5186: HeroRingID.label and ScoreRingID.label
