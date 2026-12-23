package dev.healthlog.android.designsystem

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager

/** `.simultaneousGesture(TapGesture().onEnded { })`: hears of every tap on what is below, which still gets it. A drag is none. */
fun Modifier.simultaneousTap(onEnded: () -> Unit): Modifier = pointerInput(onEnded) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (waitForUpOrCancellation(PointerEventPass.Initial) != null) onEnded()
    }
}

/**
 * `.scrollDismissesKeyboard(.interactively)`: pulling the page down puts the
 * keyboard away. On iOS it follows the finger; Android lets an app move it only
 * from version 11 on, so here it goes at the first pull.
 */
@Composable
fun Modifier.scrollDismissesKeyboard(): Modifier {
    val focus = LocalFocusManager.current
    return nestedScroll(
        remember(focus) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0 && source == NestedScrollSource.UserInput) focus.clearFocus()
                    return Offset.Zero
                }
            }
        },
    )
}
