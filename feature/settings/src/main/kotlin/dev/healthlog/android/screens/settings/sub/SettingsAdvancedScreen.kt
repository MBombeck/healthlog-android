package dev.healthlog.android.screens.settings.sub

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.AppContainer

/** The lock of the app, a setting of this device. */
@Composable
fun SettingsAdvancedScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Privacy & Security")) {
    val store = container.settingsStore
    HLPage {
        HLCard(layout = HLCardLayout.rows) {
            HLSettingsToggleRow(
                localizedString("Biometric lock"), localizedString("settings.advanced.biometricLock.description"),
                store.biometricLockEnabled, { store.biometricLockEnabled = it }, accessibilityID = "settings.advanced.biometricLockToggle",
            )
        }
    }
}

// inlined: sicherheitCard, bindable: the card above
