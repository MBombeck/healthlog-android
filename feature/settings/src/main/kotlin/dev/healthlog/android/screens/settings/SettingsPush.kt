package dev.healthlog.android.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage

/** `NavigationLink { page }` of a page that stands on a tab and in a sheet: it goes onto the stack around it. The page leaves with [LocalDismiss]. */
@Composable
internal fun rememberPush(): (title: String, page: @Composable () -> Unit) -> Unit {
    val sheet = LocalHlSheetStack.current
    val path = LocalNavigationPath.current
    return { title, page ->
        if (sheet != null) {
            sheet.push(title) { CompositionLocalProvider(LocalDismiss provides sheet::pop, content = page) }
        } else {
            path?.add(PushedPage { HLNavigationPage(LocalDismiss.current, title = title, content = page) })
        }
    }
}
