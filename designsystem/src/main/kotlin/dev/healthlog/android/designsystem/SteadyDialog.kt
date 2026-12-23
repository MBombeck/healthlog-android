package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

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
    CompositionLocalProvider(LocalDensity provides opened) { Dialog(onDismissRequest, properties, content) }
}
