package dev.healthlog.android.screens.settings.sub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.CSVImportResult
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ImportStore
import dev.healthlog.android.stores.makeImportStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task

/** Readings from a CSV file. The server first says what it would do; nothing is written before a yes. */
@Composable
fun ImportDataScreen(container: AppContainer, onBack: () -> Unit) {
    val store = rememberPageStore("import") { container.makeImportStore() }
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) Task { store.preview { resolver.openInputStream(uri) } } }
    HLNavigationPage(onBack, title = localizedString("import.title")) {
        HLPage {
            HLCard(localizedString("import.action.title"), subtitle = localizedString("import.action.subtitle")) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) { PhaseContent(store) { picker.launch(allowedContentTypes) } }
            }
        }
    }
}

@Composable
private fun PhaseContent(store: ImportStore, pick: () -> Unit) = when (val phase = store.phase) {
    is ImportStore.Phase.Idle -> PickButton(pick)
    is ImportStore.Phase.Failed -> {
        PickButton(pick)
        MessageRow("exclamationmark.triangle.fill", phase.message, isGood = false)
    }
    is ImportStore.Phase.Previewing -> ProgressRow(localizedString("import.previewing"))
    is ImportStore.Phase.Previewed -> {
        HLRowTitle(localizedString("import.preview.heading"))
        CountRow(localizedString("import.count.total"), phase.result.total)
        CountRow(localizedString("import.count.willWrite"), phase.result.writeCount)
        CountRow(localizedString("import.count.skipped"), phase.result.skipped)
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLButton(localizedString("import.commit.button"), Modifier.testTag("import.commit.button"), systemImage = "square.and.arrow.down") { Task { store.commit() } }
            HLButton(localizedString("import.cancel.button"), Modifier.testTag("import.cancel.button"), variant = HLButton.Variant.secondary, action = store::reset)
        }
    }
    is ImportStore.Phase.Importing -> ProgressRow(localizedString("import.importing"))
    is ImportStore.Phase.Done -> DoneSummary(phase.result, store::reset)
}

@Composable
private fun DoneSummary(result: CSVImportResult, again: () -> Unit) {
    MessageRow("checkmark.circle.fill", localizedString("import.done.heading"), isGood = true)
    CountRow(localizedString("import.count.inserted"), result.inserted)
    CountRow(localizedString("import.count.updated"), result.updated)
    CountRow(localizedString("import.count.skipped"), result.skipped)
    HLButton(
        localizedString("import.another.button"), Modifier.testTag("import.another.button"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary,
        action = again,
    )
}

@Composable
private fun PickButton(pick: () -> Unit) =
    HLButton(localizedString("import.pick.button"), Modifier.testTag("import.pick.button"), systemImage = "doc.badge.plus", action = pick)

@Composable
private fun CountRow(label: String, value: Int) = HLRow(label, value = HLNumberFormat.decimal(value.toDouble(), fractionDigits = 0))

@Composable
private fun MessageRow(icon: String, text: String, isGood: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    Image(icon, font = Font.hlIcon(HLIconSize.sm), foregroundStyle = if (isGood) HLColor.statusOK else HLColor.statusBad)
    Text(text, HLTextRole.prose, Modifier.weight(1f))
}

@Composable
private fun ProgressRow(label: String) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
    ProgressView(controlSize = ControlSize.small)
    Text(label, HLTextRole.prose)
}

/** Files name the same CSV by several types, depending on the app they came from. */
private val allowedContentTypes = arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain", "application/vnd.ms-excel")

// inlined: actionCard, pickButton, commitButtons, importAnotherButton, previewSummary, doneSummary, countRow, messageRow, progressRow, Tone, ok, bad, handlePick, content: the parts above
// inlined: HLSpace.md 3 of 5: the counts stand in the column of the card, which has the same gap
