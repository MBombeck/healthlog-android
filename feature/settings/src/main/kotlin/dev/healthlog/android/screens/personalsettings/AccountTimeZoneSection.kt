package dev.healthlog.android.screens.personalsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLFormList
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AccountTimeZonePrompt
import dev.healthlog.android.models.ReadingTimeZone
import dev.healthlog.android.screens.settings.rememberPush
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.stores.asksToFollowDeviceTimeZone
import dev.healthlog.android.stores.declineDeviceTimeZone
import dev.healthlog.android.stores.setAccountTimeZone
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import java.time.ZoneId

/** The time zone the server counts the days of the account in, and the question whether it should follow a phone that travelled. */
@Composable
fun AccountTimeZoneSection(settings: SettingsStore) {
    var answered by remember { mutableStateOf(false) }
    val push = rememberPush()
    val title = localizedString("settings.timeZone.title")
    Section(footer = { Text(localizedString("settings.timeZone.footer")) }) {
        HLSettingsActionRow(
            title, HLSettingsActionRow.Presents.push, Modifier.testTag("editProfile.timeZoneRow"),
            trailing = { HLSettingsRowValueText(ReadingTimeZone.placeName(settings.resolvedProfileTimeZone)) },
        ) { push(title) { AccountTimeZonePicker(settings) } }
        if (!answered && settings.asksToFollowDeviceTimeZone()) FollowPrompt(settings, HLClock.deviceZone()) { answered = true }
    }
}

@Composable
private fun FollowPrompt(settings: SettingsStore, device: ZoneId, answer: () -> Unit) {
    var isMoving by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = HLSpace.xs).testTag("editProfile.timeZone.follow"), Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("settings.timeZone.follow.prompt %@", ReadingTimeZone.placeName(device)))
        HLButtonPair(
            primary = {
                HLButton(localizedString("settings.timeZone.follow.accept"), Modifier.testTag("editProfile.timeZone.follow.accept"), isLoading = isMoving) {
                    Task {
                        isMoving = true
                        val moved = settings.setAccountTimeZone(device.id)
                        isMoving = false
                        if (moved) answer()
                    }
                }
            },
            secondary = {
                HLButton(
                    localizedString("settings.timeZone.follow.decline"), Modifier.testTag("editProfile.timeZone.follow.decline"), variant = HLButton.Variant.secondary,
                ) {
                    settings.declineDeviceTimeZone(device)
                    answer()
                }
            },
        )
    }
}

@Composable
private fun AccountTimeZonePicker(settings: SettingsStore) {
    val dismiss = LocalDismiss.current
    var query by remember { mutableStateOf("") }
    val zones = remember { AccountTimeZonePrompt.pickerZones() }
    val shown = remember(query) { AccountTimeZonePrompt.filter(zones, query = query) }
    val current = settings.resolvedProfileTimeZone.id
    HLFormList(
        shown, { it }, Modifier.testTag("editProfile.timeZonePicker"),
        above = { HLSearchField(localizedString("settings.timeZone.search"), query, { query = it }) },
    ) { identifier ->
        val zone = remember(identifier) { ZoneId.of(identifier) }
        HLChoiceRow(
            ReadingTimeZone.placeName(zone), LocaleFormats.current.genericZoneName(zone, AppLanguage.current.formattingLocale),
            Modifier.testTag("editProfile.timeZonePicker.row"), isSelected = identifier == current,
        ) {
            if (identifier != current) {
                Task { settings.setAccountTimeZone(identifier) }
                dismiss()
            }
        }
    }
}

// inlined: AccountTimeZonePickerScreen, title, zoneName: AccountTimeZonePicker, ReadingTimeZone.placeName
// inlined: HLRowTitle: HLSettingsActionRow writes the title of its row
