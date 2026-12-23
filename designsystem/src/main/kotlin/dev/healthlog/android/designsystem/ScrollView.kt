package dev.healthlog.android.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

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
    ScrollsToTop(scrollState)
    Column(
        modifier
            .imePadding()
            .fillMaxSize()
            .then(if (dismissesKeyboard) Modifier.scrollDismissesKeyboard() else Modifier)
            .verticalScroll(scrollState)
            .alwaysBounces()
            .padding(safeArea),
        content = content,
    )
}
