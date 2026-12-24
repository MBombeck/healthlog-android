package dev.healthlog.android.screens.settings.sub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLDisclosureChevron
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactState
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.models.titleKey
import dev.healthlog.android.stores.AnamnesisFactsStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task

/** One of the three questions: what holds, the answers to pick from, and what held before. */
@Composable
fun AnamnesisFactCard(kind: AnamnesisFactKind, store: AnamnesisFactsStore) {
    val state = store.state(kind)
    val history = store.history(kind)
    val isIdle = store.pendingKind == null
    HLCard(localizedString(kind.titleKey), Modifier.testTag("anamnesis.card.${kind.rawValue}")) {
        CurrentState(kind, state, isPending = store.pendingKind == kind)
        Column {
            for (value in kind.allowedValues) {
                key(value.rawValue) {
                    val isSelected = state.value == value
                    HLChoiceRow(
                        localizedString(kind.labelKey(value)), modifier = Modifier.testTag("anamnesis.choice.${kind.rawValue}.${value.rawValue}"),
                        isSelected = isSelected, mode = HLChoiceRow.Mode.singleOpen, enabled = isIdle,
                    ) { if (!isSelected) Task { store.setValue(value, kind) } }
                }
            }
        }
        if (state.isRecorded) {
            HLDeleteButton(
                HLDeleteButton.Form.row,
                HLDeleteAction.confirmed(title = localizedString("settings.anamnesis.remove.confirm.title")) { store.removeCurrent(kind) },
                Modifier.testTag("anamnesis.remove.${kind.rawValue}"),
                title = localizedString("anamnesis.action.remove"),
                enabled = isIdle,
            )
        }
        if (history.isNotEmpty()) HistoryDisclosure(kind, history)
    }
}

/** Here "nobody answered" and "none" part ways. */
@Composable
private fun CurrentState(kind: AnamnesisFactKind, state: AnamnesisFactState, isPending: Boolean) = Column(
    Modifier.fillMaxWidth(),
    Arrangement.spacedBy(HLSpace.xs),
) {
    when (state) {
        AnamnesisFactState.NeverRecorded -> HLBadge(
            localizedString("anamnesis.state.neverRecorded"), Modifier.testTag("anamnesis.state.neverRecorded.${kind.rawValue}"), icon = "questionmark.circle",
        )
        is AnamnesisFactState.Unreadable -> {
            HLBadge(
                localizedString("anamnesis.state.unreadable"), Modifier.testTag("anamnesis.state.unreadable.${kind.rawValue}"), icon = "lock.slash",
                tone = HLBadge.Tone.warning,
            )
            Text(localizedString("anamnesis.state.unreadable.hint"), HLTextRole.rowSubtitle)
            Text(state.revision.validityText, HLTextRole.rowSubtitle)
        }
        is AnamnesisFactState.Recorded -> {
            Row(
                Modifier.fillMaxWidth().testTag("anamnesis.state.recorded.${kind.rawValue}"), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                    HLRowTitle(localizedString(kind.labelKey(state.value)), Modifier.weight(1f, fill = false))
                    state.revision.provenance.labelKey?.let {
                        HLBadge(localizedString(it), tone = if (state.revision.isCorrection) HLBadge.Tone.info else HLBadge.Tone.neutral)
                    }
                }
                if (isPending) ProgressView(controlSize = ControlSize.small)
            }
            Text(state.revision.validityText, HLTextRole.rowSubtitle)
        }
    }
}

/** What held before, folded. */
@Composable
private fun HistoryDisclosure(kind: AnamnesisFactKind, history: List<AnamnesisFactRevision>) {
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val folded = localizedString(if (showHistory) "Expanded" else "Collapsed")
    Column {
        HLRowButton({ showHistory = !showHistory }, Modifier.testTag("anamnesis.history.${kind.rawValue}").semantics { stateDescription = folded }) {
            Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                Text(localizedString("anamnesis.history.title"), HLTextRole.groupHeader)
                Text(
                    HLNumberFormat.decimal(history.size.toDouble(), fractionDigits = 0), Modifier.weight(1f), Font.hlCaption2.weight(Font.Weight.semibold),
                    HLText.secondary,
                )
                HLDisclosureChevron(expanded = showHistory)
            }
        }
        AnimatedVisibility(
            showHistory,
            enter = fadeIn(hlAnimation(swiftUISmooth())) + expandVertically(hlAnimation(swiftUISmooth())),
            exit = fadeOut(hlAnimation(swiftUISmooth())) + shrinkVertically(hlAnimation(swiftUISmooth())),
        ) { AnamnesisFactHistoryList(history, kind, Modifier.padding(top = HLSpace.xs)) }
    }
}
// inlined: currentStateRow, valueChoices, choiceRow, removeRow, historyDisclosure, validityLine: the parts of the card
// inlined: HLSpace.xs 3 of 4: one column holds each state of an answer
