package dev.healthlog.android.screens.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.RecordSearchPage
import dev.healthlog.android.stores.RecordSearchStore

/**
 * The search over the whole record, behind the magnifier of the More tab. The
 * words stay while a hit is open; the field takes the keyboard only on the way in.
 *
 * @param open the page of a hit, on the same stack
 */
@Composable
fun RecordSearchScreen(store: RecordSearchStore, open: (RecordSearchPage) -> Unit, onBack: () -> Unit) {
    val field = remember { FocusRequester() }
    LaunchedEffect(store) { if (!store.isActive) field.requestFocus() }
    HLNavigationPage(onBack, Modifier.testTag("search.screen"), title = localizedString("search.title")) {
        HLForm {
            HLSearchField(localizedString("search.title"), store.query, { store.query = it }, Modifier.focusRequester(field).testTag("search.field"))
            if (store.phase == RecordSearchStore.Phase.Idle) {
                HLEmptyState(HLTabHeaderAction.searchSymbol, localizedString("search.title"), message = localizedString("search.scope"))
            } else {
                RecordSearchSections(store, open)
            }
        }
    }
}

// inlined: RecordSearchPageBody: the page above
