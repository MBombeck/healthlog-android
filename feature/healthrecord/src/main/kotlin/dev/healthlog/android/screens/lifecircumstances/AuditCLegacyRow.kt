package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.localized

object AuditCLegacyRow {
    /** In the words of that question, where "none" is "I don't drink alcohol". */
    fun valueLabel(revision: AnamnesisFactRevision): String = revision.value?.let { localized(AnamnesisFactKind.alcoholPattern.labelKey(it)) } ?: ""
}

/** The one word about alcohol from before the questionnaire, and its removal. */
@Composable
internal fun AuditCLegacyRow(revision: AnamnesisFactRevision, store: LifeCircumstancesStore, model: AuditCModel) = Column(
    Modifier.fillMaxWidth(),
    Arrangement.spacedBy(HLSpace.xs),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}.testTag("life.auditC.legacy"), Arrangement.spacedBy(HLSpace.xxs)) {
            Text(localizedString("life.auditC.legacy.label %@", AuditCLegacyRow.valueLabel(revision)), font = Font.hlSubhead, foregroundStyle = HLText.primary)
            Text(localizedString("life.auditC.legacy.hint"), HLTextRole.rowSubtitle)
        }
        HLDeleteButton(
            HLDeleteButton.Form.icon,
            HLDeleteAction.confirmed(
                title = localizedString("life.auditC.legacy.removeConfirmTitle"), message = localizedString("life.auditC.legacy.removeConfirmBody"),
                word = localizedString("life.auditC.legacy.remove"),
            ) {
                model.askLegacyRemoval()
                model.removeLegacy(store)
            },
            Modifier.testTag("life.auditC.legacy.remove"),
            title = localizedString("life.auditC.legacy.remove"),
            enabled = !model.isRemovingLegacy,
        )
    }
    if (model.isConfirmingLegacyRemoval) model.legacyRemoveError?.let { HLFormErrorText(it) }
}
