package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.lifecircumstances.AuditCHistoryEntry
import dev.healthlog.android.models.lifecircumstances.AuditCInstrument
import dev.healthlog.android.models.lifecircumstances.AuditCResult
import dev.healthlog.android.models.lifecircumstances.LifeAuditC
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.localized

/** The section about alcohol: the newest result, the ones before it, and the questionnaire. */
@Composable
internal fun AuditCSection(auditC: LifeAuditC, store: LifeCircumstancesStore, model: AuditCModel) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    LifeDerivedLine(localizedString("life.auditC.intro"), identifier = "life.auditC.intro")
    auditC.latest?.let { AuditCResultBlock(it) }
    if (auditC.history.isNotEmpty()) AuditCHistoryList(auditC.history, store, model)
    store.legacyAlcohol?.let { AuditCLegacyRow(it, store, model) }
    auditC.instrument?.let { instrument ->
        Column(Modifier.fillMaxWidth()) {
            LifeFold(model.isFormOpen) { AuditCForm(instrument, store, model) }
            LifeFold(!model.isFormOpen) { StartRow(auditC, instrument, model) }
        }
    }
}

@Composable
private fun StartRow(auditC: LifeAuditC, instrument: AuditCInstrument, model: AuditCModel) = Column(
    Modifier.fillMaxWidth(),
    Arrangement.spacedBy(HLSpace.xs),
) {
    if (auditC.offerDue) LifeDerivedLine(localizedString("life.auditC.offerDue"), secondary = true, identifier = "life.auditC.offerDue")
    HLButton(
        localizedString(if (auditC.latest == null) "life.auditC.start" else "life.auditC.again"), Modifier.testTag("life.auditC.start"),
        variant = if (auditC.offerDue) HLButton.Variant.primary else HLButton.Variant.secondary,
    ) { model.open(instrument) }
}

object AuditCResultBlock {
    /** Above or below the cut-off only as the server says it. */
    fun verdict(result: AuditCResult): String? = when (val cutoff = result.cutoff) {
        is AuditCResult.Cutoff.Known -> when (result.aboveCutoff) {
            true -> localized("life.auditC.result.above %lld", cutoff.cutoff.value)
            false -> localized("life.auditC.result.below %lld", cutoff.cutoff.value)
            null -> null
        }
        AuditCResult.Cutoff.NoSex -> localized("life.auditC.result.noCutoff")
        AuditCResult.Cutoff.Unreadable -> null
    }
}

/** The newest result: the sum, the date, the verdict and its source. */
@Composable
internal fun AuditCResultBlock(result: AuditCResult) = Column(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("life.auditC.result"),
    Arrangement.spacedBy(HLSpace.xxs),
) {
    Text(localizedString("life.auditC.result.score %lld", result.totalScore), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
    Text(HLDateFormat.date(result.takenAt, HLDateFormat.Style.long), HLTextRole.rowSubtitle)
    AuditCResultBlock.verdict(result)?.let { LifeDerivedLine(it) }
    (result.cutoff as? AuditCResult.Cutoff.Known)?.let { LifeSourceLink(it.cutoff.sourceLabel, it.cutoff.sourceURL) }
}

/** Every entry by its sum, each with its removal. */
@Composable
internal fun AuditCHistoryList(entries: List<AuditCHistoryEntry>, store: LifeCircumstancesStore, model: AuditCModel) = Column(
    Modifier.fillMaxWidth(),
    Arrangement.spacedBy(HLSpace.xs),
) {
    HLCardLabel(localizedString("life.auditC.history"))
    for (entry in entries) {
        key(entry.id) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                HistoryRow(entry, store, model)
                if (model.confirmingRemovalID == entry.id) model.removeError?.let { HLFormErrorText(it) }
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: AuditCHistoryEntry, store: LifeCircumstancesStore, model: AuditCModel) {
    val date = HLDateFormat.date(entry.takenAt, HLDateFormat.Style.abbreviated)
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(
            localizedString("life.auditC.historyEntry %@ %lld", date, entry.totalScore), Modifier.weight(1f).testTag("life.auditC.history.${entry.id}"), Font.hlSubhead,
            HLText.primary,
        )
        HLDeleteButton(
            HLDeleteButton.Form.icon,
            HLDeleteAction.confirmed(
                title = localizedString("life.auditC.removeConfirmTitle"), message = localizedString("life.auditC.removeConfirmBody"),
                word = localizedString("life.auditC.remove"),
            ) {
                model.askRemoval(entry.id)
                model.remove(entry.id, store)
            },
            Modifier.testTag("life.auditC.history.remove.${entry.id}").semantics { stateDescription = date },
            title = localizedString("life.auditC.remove"),
            enabled = model.removingID == null,
        )
    }
}
// inlined: accessibilityText: the merged texts of the block, the source among them
// inlined: easeInOut 0.2, t_life_source_d279: LifeFold and LifeSourceLink
