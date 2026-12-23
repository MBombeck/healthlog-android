package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

/** `.interactiveDismissDisabled(_:)`: the sheet around this content leaves only through its own buttons. */
@Composable
fun InteractiveDismissDisabled(isDisabled: Boolean = true) {
    val host = LocalHLSheetHost.current
    SideEffect { host?.interactiveDismissDisabled = isDisabled }
}
