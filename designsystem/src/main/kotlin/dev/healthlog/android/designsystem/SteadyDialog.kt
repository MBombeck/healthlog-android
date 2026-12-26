package dev.healthlog.android.designsystem

import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * A window over the page that stays the same one. The `Dialog` of Compose
 * makes a new window as soon as the density changes, and with it everything
 * the old one remembered: a larger text size would empty a half-filled form.
 * This window keeps the density it opened with; what stands in it follows the
 * new one, its own view says so.
 */
@Composable
internal fun SteadyDialog(onDismissRequest: () -> Unit, properties: DialogProperties, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val opened = remember { density }
    CompositionLocalProvider(LocalDensity provides opened) {
        Dialog(onDismissRequest, properties) {
            if (!properties.decorFitsSystemWindows) {
                val window = (LocalView.current.parent as? DialogWindowProvider)?.window
                val isLight = HLAppearance.colorScheme == ColorScheme.light
                SideEffect { window?.drawUnderSystemBars(isLight) }
            }
            content()
        }
    }
}

/** The window of a dialog does not say that it draws behind the bars of the system, and Android fills them with black. */
@Suppress("DEPRECATION") // The way that also works before Android 11 and before Android 15.
private fun Window.drawUnderSystemBars(isLight: Boolean) {
    addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    statusBarColor = Color.TRANSPARENT
    navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isNavigationBarContrastEnforced = false
    // Dark symbols on a light page.
    val flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    decorView.systemUiVisibility = if (isLight) decorView.systemUiVisibility or flags else decorView.systemUiVisibility and flags.inv()
}
