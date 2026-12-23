package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.SecureField
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.hlSecretEntry
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.ServerAddressDraft
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.ServerAccessHeaders
import dev.healthlog.android.util.localized

object ServerAccessHeadersEditor {
    const val errorIdentifier = "serverAccessHeaders.error"

    fun rows(from: List<ServerAccessHeader>): List<ServerAddressDraft.Row> = from.map { ServerAddressDraft.Row(it) }

    fun headers(from: List<ServerAddressDraft.Row>): List<ServerAccessHeader> = from.map { ServerAccessHeader(name = it.name, value = it.value) }

    fun saveFailureMessage(`for`: Exception): String =
        if (`for` is ServerAccessHeaders.ValidationError) message(`for`) else localized("Couldn't save the headers: %@", HLError.userFacingText(`for`))

    fun message(`for`: ServerAccessHeaders.ValidationError): String = when (`for`) {
        is ServerAccessHeaders.ValidationError.EmptyName -> localized("Header %lld needs a name.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.InvalidName ->
            localized("Header %lld: use only letters, digits, hyphens, dots and underscores in the name.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.ReservedName -> localized("Header %lld: HealthLog sets this header itself.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.DuplicateName -> localized("Header %lld appears twice.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.EmptyValue -> localized("Header %lld needs a value.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.InvalidValue ->
            localized("Header %lld: the value contains characters that cannot be sent.", `for`.index + 1)
        is ServerAccessHeaders.ValidationError.TooMany -> localized("At most %lld headers.", ServerAccessHeaders.maximumCount)
    }

    /** The names of the preset that are not there yet, with empty values. */
    internal fun add(preset: ServerAccessHeaders.Preset, to: List<ServerAddressDraft.Row>): List<ServerAddressDraft.Row> =
        to + preset.headerNames.filter { name -> to.none { it.name.equals(name, ignoreCase = true) } }.map { ServerAddressDraft.Row(name = it, value = "") }
}

/** The presets and the rows of the extra headers, without a save button. The host keeps the rows and hears of every change. */
@Composable
fun ServerAccessHeadersEditor(rows: List<ServerAddressDraft.Row>, onChange: (List<ServerAddressDraft.Row>) -> Unit, modifier: Modifier = Modifier) {
    var showsValues by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        PresetCard(rows, onChange)
        HLCard(localizedString("Headers"), footer = localizedString("server.accessHeaders.footer")) {
            if (rows.isEmpty()) {
                HLEmptyNote(localizedString("No headers. Requests go to the server unchanged."))
            } else {
                for (row in rows) {
                    key(row.id) {
                        RowEditor(
                            row,
                            showsValues,
                            onChange = { changed -> onChange(rows.map { if (it.id == changed.id) changed else it }) },
                            onRemove = { onChange(rows.filterNot { it.id == row.id }) },
                        )
                    }
                }
                HLSettingsToggleRow(
                    title = localizedString("Show values"), description = null, isOn = showsValues, onChange = { showsValues = it },
                    accessibilityID = "serverAccessHeaders.showValues",
                )
            }
        }
    }
}

@Composable
private fun PresetCard(rows: List<ServerAddressDraft.Row>, onChange: (List<ServerAddressDraft.Row>) -> Unit) = HLCard(
    localizedString("Presets"),
    subtitle = localizedString("Fills in the header names. Paste the values from your proxy."),
    layout = HLCardLayout.rows,
) {
    HLSettingsActionRow("Cloudflare Access", HLSettingsActionRow.Presents.create, Modifier.testTag("serverAccessHeaders.preset.cloudflare")) {
        onChange(ServerAccessHeadersEditor.add(ServerAccessHeaders.Preset.cloudflareAccess, to = rows))
    }
    HLSettingsActionRow("Pangolin", HLSettingsActionRow.Presents.create, Modifier.testTag("serverAccessHeaders.preset.pangolin")) {
        onChange(ServerAccessHeadersEditor.add(ServerAccessHeaders.Preset.pangolin, to = rows))
    }
    HLSettingsActionRow(localizedString("Other header"), HLSettingsActionRow.Presents.create, Modifier.testTag("serverAccessHeaders.addCustom")) {
        onChange(rows + ServerAddressDraft.Row(name = "", value = ""))
    }
}

@Composable
private fun RowEditor(row: ServerAddressDraft.Row, showsValues: Boolean, onChange: (ServerAddressDraft.Row) -> Unit, onRemove: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedRectangle(HLRadius.sm)).background(HLSurface.tertiary).padding(HLSpace.md),
    Arrangement.spacedBy(HLSpace.xs),
) {
    val plain = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        HLDeleteButton(HLDeleteButton.Form.remove, HLDeleteAction.undoable { onRemove() })
        TextField(
            localizedString("Name"), row.name, { onChange(row.copy(name = it)) }, Modifier.weight(1f).testTag("serverAccessHeaders.name"),
            Font.hlHeadline, keyboardOptions = plain,
        )
    }
    val value = Modifier.testTag("serverAccessHeaders.value")
    if (showsValues) {
        TextField(localizedString("Value"), row.value, { onChange(row.copy(value = it)) }, value, Font.hlBody, keyboardOptions = plain)
    } else {
        SecureField(localizedString("Value"), row.value, { onChange(row.copy(value = it)) }, value, Font.hlBody, keyboardOptions = hlSecretEntry)
    }
}
