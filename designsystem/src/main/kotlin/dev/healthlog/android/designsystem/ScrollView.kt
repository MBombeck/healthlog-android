package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp

/**
 * `ScrollView { VStack { } }` of a page that is no [HLPage], for example a step
 * of the setup. Bars are kept free inside the content, so it scrolls under
 * them; the keyboard makes the view shorter, so a field is never behind it.
 *
 * @param dismissesKeyboard `.scrollDismissesKeyboard(.interactively)`: pulling the page down lowers the keyboard
 */
@Composable
fun ScrollView(
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    dismissesKeyboard: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val safeArea = LocalSafeAreaInsets.current
    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val controller = LocalSoftwareKeyboardController.current
    val dismiss = remember(controller) { KeyboardDismissal(controller) }
    ScrollsToTop(scrollState)
    Column(
        modifier
            .fillMaxSize()
            .padding(bottom = keyboard)
            .then(if (dismissesKeyboard) Modifier.nestedScroll(dismiss) else Modifier)
            .verticalScroll(scrollState)
            .alwaysBounces()
            .padding(top = safeArea.calculateTopPadding(), bottom = (safeArea.calculateBottomPadding() - keyboard).coerceAtLeast(0.dp)),
        content = content,
    )
}

private class KeyboardDismissal(private val keyboard: SoftwareKeyboardController?) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput && available.y > 0) keyboard?.hide()
        return Offset.Zero
    }
}
