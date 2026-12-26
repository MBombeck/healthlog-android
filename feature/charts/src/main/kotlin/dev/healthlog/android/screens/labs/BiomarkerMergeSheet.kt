package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.labs.BiomarkerDTO
import dev.healthlog.android.models.labs.BiomarkerMergeRequest
import dev.healthlog.android.models.labs.BiomarkerMergeResult
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.labs.LabsRefusal
import dev.healthlog.android.stores.LabsStore
import dev.healthlog.android.stores.merge
import dev.healthlog.android.stores.previewMerge
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.util.Locale

/** The `@State` of the sheet. */
internal class BiomarkerMergeState(private val store: LabsStore, val target: BiomarkerDTO) {
    var selected: Set<String> by mutableStateOf(emptySet())
        private set

    /** What the merge would do, for the markers chosen at that moment. */
    var preview: BiomarkerMergeResult? by mutableStateOf(null)
        private set
    var merged: BiomarkerMergeResult? by mutableStateOf(null)
        private set
    var isWorking by mutableStateOf(false)
        private set
    var inlineError: String? by mutableStateOf(null)
        private set
    val candidates: List<BiomarkerDTO> get() = store.biomarkers.filter { it.id != target.id }

    /** Another choice makes the preview untrue. */
    fun toggle(id: String) {
        val next = when {
            id in selected -> selected - id
            selected.size < BiomarkerMergeRequest.maxSources -> selected + id
            else -> return
        }
        selected = next
        preview = null
        inlineError = null
    }

    suspend fun check() = work { store.previewMerge(into = target.id, sources = selected.toList())?.also { preview = it } }

    suspend fun confirm() = work { store.merge(into = target.id, sources = selected.toList())?.also { merged = it } }

    private suspend fun work(run: suspend () -> BiomarkerMergeResult?) {
        if (isWorking) return
        isWorking = true
        inlineError = null
        try {
            if (run() == null) inlineError = store.lastError ?: localized("labs.save.failed")
        } finally {
            isWorking = false
        }
    }
}

/** Puts other markers into this one: choose, look at what would happen, then confirm. Nothing takes it back. */
@Composable
fun BiomarkerMergeSheet(store: LabsStore, target: BiomarkerDTO) {
    val state = remember(target.id) { BiomarkerMergeState(store, target) }
    HLSheetScaffold(localizedString("labs.merge.title"), isDirty = state.merged == null && state.selected.isNotEmpty()) {
        HLForm { state.merged?.let { DoneSection(it) } ?: state.PickerForm() }
    }
}

@Composable
private fun DoneSection(result: BiomarkerMergeResult) {
    val dismiss = LocalDismiss.current
    Section(Modifier.testTag("labs.merge.done"), header = { HLSectionHeader(localizedString("labs.merge.done.header")) }) {
        for (line in BiomarkerMergeCopy.doneLines(result)) Text(line)
        HLSettingsActionRow(localizedString("labs.merge.done.close"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("labs.merge.done.close"), icon = "checkmark") { dismiss() }
    }
}

@Composable
private fun BiomarkerMergeState.PickerForm() {
    Section(
        header = { HLSectionHeader(localizedString("labs.merge.into %@", target.name)) },
        footer = { Text(localizedString("labs.merge.pick.footer")) },
    ) {
        for (marker in candidates) {
            key(marker.id) {
                HLChoiceRow(
                    marker.name, LabUnit.standalone(marker.unit), Modifier.testTag("labs.merge.candidate.${marker.id}"), isSelected = marker.id in selected,
                    mode = HLChoiceRow.Mode.multiple,
                ) { toggle(marker.id) }
            }
        }
    }
    val preview = preview
    if (preview != null) {
        Section(Modifier.testTag("labs.merge.preview"), header = { HLSectionHeader(localizedString("labs.merge.preview.header")) }) {
            for (source in preview.sources) Text(BiomarkerMergeCopy.sourceLine(source))
            for (line in BiomarkerMergeCopy.summaryLines(preview)) Text(line, HLTextRole.rowSubtitle)
        }
    }
    inlineError?.let { Section { HLFormErrorText(it) } }
    if (preview != null && !preview.hasRefusal) {
        Section(footer = { Text(localizedString("labs.merge.noUndo")) }) {
            HLDeleteButton(
                HLDeleteButton.Form.row,
                HLDeleteAction.confirmed(localizedString("labs.merge.title"), localizedString("labs.merge.noUndo"), localizedString("labs.merge.confirm"), "arrow.triangle.merge") { confirm() },
                Modifier.testTag("labs.merge.confirm"), title = localizedString("labs.merge.confirm"), enabled = !isWorking,
            )
        }
    } else {
        Section {
            HLSettingsActionRow(
                localizedString("labs.merge.check"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("labs.merge.check"), icon = "magnifyingglass",
                enabled = selected.isNotEmpty() && !isWorking,
            ) { Task { check() } }
        }
    }
}

/** The sentences of a merge, from what the server says it does. */
object BiomarkerMergeCopy {
    fun sourceLine(source: BiomarkerMergeResult.Source): String {
        val what = when (source.conversion) {
            BiomarkerMergeResult.Conversion.none -> localized("labs.merge.source.same")
            BiomarkerMergeResult.Conversion.converted -> localized("labs.merge.source.converted")
            BiomarkerMergeResult.Conversion.refused, BiomarkerMergeResult.Conversion.unknown -> localized("labs.merge.source.refused")
        }
        return localized("labs.merge.source %@ %lld %@", source.name, source.readingCount, what)
    }

    fun summaryLines(preview: BiomarkerMergeResult): List<String> {
        if (preview.hasRefusal) {
            val reasons = preview.sources
                .filter { it.conversion != BiomarkerMergeResult.Conversion.none && it.conversion != BiomarkerMergeResult.Conversion.converted }
                .map { LabsRefusal.unitMismatchSentence(reason = it.refusal.orEmpty()) }
            return reasons.distinct() + localized("labs.merge.refused")
        }
        return listOfNotNull(localized("labs.merge.moves %lld %lld", preview.movedReadings, preview.convertedReadings), aliasesLine(preview), adoptedPanelLine(preview))
    }

    fun doneLines(result: BiomarkerMergeResult): List<String> =
        listOfNotNull(localized("labs.merge.done.moved %lld %lld", result.movedReadings, result.convertedReadings), aliasesLine(result), adoptedPanelLine(result))

    private fun aliasesLine(result: BiomarkerMergeResult): String? =
        if (result.aliasesAdded.isEmpty()) null else localized("labs.merge.aliases %@", LocaleFormats.current.list(result.aliasesAdded, Locale.getDefault()))

    /** The panel the marker that stays takes over, having had none. */
    fun adoptedPanelLine(result: BiomarkerMergeResult): String? {
        val panel = LabPanelName.display(result.adoptedPanel) ?: return null
        return if (result.dryRun) localized("labs.merge.adoptsPanel %@", panel) else localized("labs.merge.adoptedPanel %@", panel)
    }
}

// inlined: pickerForm, candidateRow, previewSection, actionSection, doneSection: PickerForm and DoneSection
