package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.shared.FormSaveGate
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlinx.coroutines.isActive

object PenInventoryView {
    /** The brand and what it holds; a pen without a brand is named by its strength. */
    fun rowLines(manufacturer: String, doseStrength: String, dispensedAt: Instant, notes: String?): Pair<String, String?> {
        val received = localized("Received %@", HLDateFormat.date(dispensedAt))
        val note = notes?.replace('\n', ' ')
        return if (manufacturer.isEmpty()) {
            doseStrength to HLRowDetail.text(received, note)
        } else {
            manufacturer to HLRowDetail.text(doseStrength, received, note)
        }
    }
}

/** The pens of a medication: the one in use, how many are left, and the others. */
@Composable
fun PenInventoryView(store: PenInventoryStore, onAdd: () -> Unit) = HlDeleteConfirmation {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
        HLSectionHeader(localizedString("Pen stock"), rank = HLSectionRank.area)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            store.activePen?.let { ActivePenCard(it) { Task { store.markFinished(it.id) } } }
            HLCard {
                val locale = LocalLocale.current.platformLocale
                HLFactGroup {
                    HLFactRow(localizedString("In stock"), LocaleFormats.current.number(store.unopenedCount.toDouble(), 0, 0, locale))
                    HLFactRow(localizedString("Used up"), LocaleFormats.current.number(store.finishedPens.size.toDouble(), 0, 0, locale))
                }
            }
            val title = localizedString("glp1.pen.delete.confirm.title")
            val message = localizedString("glp1.pen.delete.confirm.message")
            HLCard(layout = HLCardLayout.rows) {
                for (pen in store.pens.filter { !it.isActive }) key(pen.id) {
                    Glp1RowActions(
                        markUsedUp = if (pen.isFinished) null else ({ Task { store.markFinished(pen.id) } }),
                        delete = HLDeleteAction.confirmed(title, message) { store.delete(pen.id) },
                    ) { PenRow(pen) }
                }
                HLSettingsActionRow(localizedString("Add pen"), HLSettingsActionRow.Presents.create, Modifier.testTag("glp1.pen.add"), action = onAdd)
            }
        }
    }
}

@Composable
private fun ActivePenCard(pen: PenInventoryEntrySnapshot, onMarkFinished: () -> Unit) = HLCard {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
            Image("syringe.fill", font = Font.hlIcon(HLIconSize.lg), foregroundStyle = HLAccent.userBrandTint)
            Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
                Text(localizedString("Currently in use"), HLTextRole.footnote)
                if (pen.manufacturer.isNotEmpty()) Text(pen.manufacturer, HLTextRole.objectName)
                if (pen.doseStrength.isNotEmpty()) Text(pen.doseStrength, HLTextRole.factLabel)
            }
        }
        val hint = localizedString("Marks the active pen as used up.")
        pen.firstUsedAt?.let { Text(localizedString("Started on %@", HLDateFormat.date(it)), HLTextRole.footnote) }
        HLLinkButton(
            localizedString("Mark as used up"), Modifier.testTag("glp1.pen.markUsedUp").semantics { onClick(hint, null) }, "checkmark.circle", HLLinkButton.Alignment.leading, action = onMarkFinished,
        )
    }
}

@Composable
private fun PenRow(pen: PenInventoryEntrySnapshot) {
    val (title, detail) = PenInventoryView.rowLines(pen.manufacturer, pen.doseStrength, pen.dispensedAt, pen.notes)
    val status = if (pen.isFinished) HLRowStatus(localizedString("Used up")) else HLRowStatus(localizedString("In stock"), tone = HLBadge.Tone.info)
    HLRow(title, detail = detail, status = status)
}

/** What a new pen is filled in with: the brand of the catalogue and the strength of the medication. */
data class PenInventoryPrefill(val manufacturer: String?, val doseStrength: String?)

/** The `@State` of the sheet. */
private class PenInventoryEditState(private val prefill: PenInventoryPrefill?) {
    private val openedAt = HLClock.now()
    var manufacturer by mutableStateOf(prefill?.manufacturer.orEmpty())
    var doseStrength by mutableStateOf(prefill?.doseStrength.orEmpty())
    var dispensedAt: Instant by mutableStateOf(openedAt)
    var markActiveNow by mutableStateOf(false)
    var notes by mutableStateOf("")
    val gate = FormSaveGate()

    val isDirty: Boolean
        get() = manufacturer != prefill?.manufacturer.orEmpty() || doseStrength != prefill?.doseStrength.orEmpty() ||
            !Calendar(HLClock.zone()).isDate(dispensedAt, inSameDayAs = openedAt) || markActiveNow || notes.isNotEmpty()
    val isValid: Boolean
        get() = manufacturer.isNotBlank() && doseStrength.isNotBlank()
}

@Composable
fun PenInventoryEditSheet(prefill: PenInventoryPrefill?, onSave: suspend (String, String, Instant, Instant?, String?) -> HLError?) {
    val state = remember { PenInventoryEditState(prefill) }
    HLSheetScaffold(
        localizedString("Log pen"),
        action = HLSheetAction.add(isEnabled = state.isValid) {
            state.gate.submit {
                onSave(
                    state.manufacturer.trimmingWhitespacesAndNewlines(), state.doseStrength.trimmingWhitespacesAndNewlines(), state.dispensedAt,
                    if (state.markActiveNow) HLClock.now() else null, state.notes.trimmingWhitespacesAndNewlines().ifEmpty { null },
                )
            }
        },
        isDirty = state.isDirty,
        confirmIdentifier = "glp1.sheet.save",
    ) {
        HLForm {
            Section(header = { HLSectionHeader(localizedString("med.inventory.container.pen")) }) {
                TextField(localizedString("Manufacturer / brand"), state.manufacturer, { state.manufacturer = it }, Modifier.fillMaxWidth().testTag("glp1.pen.manufacturer"))
                TextField(localizedString("Dose strength"), state.doseStrength, { state.doseStrength = it }, Modifier.fillMaxWidth().testTag("glp1.pen.doseStrength"))
            }
            Section(header = { HLSectionHeader(localizedString("Procured")) }) {
                DatePicker(state.dispensedAt, { state.dispensedAt = it }, displayedComponents = setOf(DatePickerComponent.date)) { HLRowTitle(localizedString("Date")) }
                Toggle(state.markActiveNow, { state.markActiveNow = it }, Modifier.testTag("glp1.pen.active")) { HLRowTitle(localizedString("Get started now")) }
            }
            Section(header = { HLSectionHeader(localizedString("Note")) }) {
                TextField(localizedString("Optional"), state.notes, { state.notes = it }, Modifier.fillMaxWidth(), growsVertically = true, minLines = 3, maxLines = 6)
            }
            state.gate.error?.let { Section { HLFormErrorText(it.userFacingDescription) } }
        }
    }
}

// inlined: stockSummary, penListCard: PenInventoryView
// inlined: catalogPrefill, showsAddRowOnly: GLP1DetailStack opens the sheet and lays the rows of the empty journals out itself
