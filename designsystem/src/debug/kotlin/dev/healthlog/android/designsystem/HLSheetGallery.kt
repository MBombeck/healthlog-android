package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.util.HLClock
import java.time.Instant

/** The sheets of the gallery, and a whole form in one. */
object HLSheetGallery {
    enum class Page(val title: String) {
        /** Shows something: only the cross. */
        plain("Hinweis zur Messung"),

        /** A form: cross and check mark. */
        action("Blutdruck eintragen"),

        /** At half height. */
        medium("Halbe Höhe"),

        /** As high as its content, with a page to go to. */
        info("Ruhepuls"),

        /** Every control of a form. */
        form("Formular"),
    }
}

@Composable
fun HLSheetGallery(page: HLSheetGallery.Page?, onDismiss: () -> Unit) = Sheet(page, onDismiss) { shown ->
    when (shown) {
        HLSheetGallery.Page.plain -> HLSheetScaffold(shown.title) { sheetBody() }
        HLSheetGallery.Page.action -> HLSheetScaffold(shown.title, action = HLSheetAction.save { true }, isDirty = true) { sheetBody() }
        HLSheetGallery.Page.medium -> HLSheetScaffold(shown.title, size = HLSheetSize.Standard) { sheetBody() }
        HLSheetGallery.Page.info -> HLInfoSheet(HLChartBlocksGallery.info)
        HLSheetGallery.Page.form -> HLSheetScaffold(shown.title, action = HLSheetAction.add(isEnabled = false) { true }) { formBody() }
    }
}

@Composable
private fun sheetBody() = HLForm {
    Section {
        HLRowLayout("Systolisch", trailing = { Text("128 mmHg", font = Font.hlBody, foregroundStyle = HLText.secondary) })
        HLRowLayout("Diastolisch", trailing = { Text("82 mmHg", font = Font.hlBody, foregroundStyle = HLText.secondary) })
    }
    // The same rows as in a card: action and remove.
    Section {
        HLSettingsActionRow("Token anlegen", HLSettingsActionRow.Presents.create) {}
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLDeleteButton(HLDeleteButton.Form.remove, HLDeleteAction.undoable {})
            HLRowLayout("08:00", Modifier.weight(1f))
        }
    }
}

@Composable
private fun formBody() {
    var name by remember { mutableStateOf("Lisinopril") }
    var secret by remember { mutableStateOf("geheim") }
    var unit by remember { mutableStateOf("mg") }
    var isOn by remember { mutableStateOf(true) }
    var count by remember { mutableIntStateOf(2) }
    var time by remember { mutableStateOf<Instant>(HLClock.now()) }
    HLForm {
        Section(header = { HLSectionHeader("Angaben") }, footer = { Text("So steht es auf der Packung.") }) {
            HLFormField("Name") { TextField("Name", name, { name = it }, Modifier.testTag("blocks.form.name")) }
            HLFormField("Notiz") { TextField("Optional", "", {}) }
            HLFormField("Kennwort") { SecureField("Kennwort", secret, { secret = it }) }
            HLFormPicker("Einheit", unit, { unit = it }, listOf("mg", "µg", "ml"), Modifier.testTag("blocks.form.unit")) { it }
        }
        Section(header = { HLSectionHeader("Einnahme") }) {
            Toggle(isOn, { isOn = it }) { Text("Erinnern", font = Font.hlBody, foregroundStyle = HLText.primary) }
            Stepper(count, 1..4, { count = it }) { Text("$count mal täglich", font = Font.hlBody, foregroundStyle = HLText.primary) }
            DatePicker(time, { time = it }, Modifier.testTag("blocks.form.date")) { Text("Beginn", font = Font.hlBody, foregroundStyle = HLText.primary) }
            HLDeleteButton(HLDeleteButton.Form.row, HLDeleteAction.undoable {})
        }
    }
}
