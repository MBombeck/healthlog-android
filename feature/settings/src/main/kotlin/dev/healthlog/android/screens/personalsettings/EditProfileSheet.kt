package dev.healthlog.android.screens.personalsettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AppContainer

/** The profile from the account page and from the picture in the headers. */
@Composable
fun EditProfileSheet(container: AppContainer) {
    val state = remember { EditProfileState(container.settingsStore) }
    HLSheetScaffold(localizedString("Edit Profile"), action = HLSheetAction.done(), trailing = { SavedCue(state) }) { EditProfileForm(container, state) }
}


// inlined: EditProfileScreen: EditProfileForm, the page without its bar
