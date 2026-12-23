package dev.healthlog.android.designsystem

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import java.util.UUID

/**
 * `NavigationLink { page }`: a page pushed as it stands, without a route.
 * What it shows comes from the stores it was built from, so it stays current.
 */
class PushedPage(val content: @Composable () -> Unit) {
    private val id = UUID.randomUUID().toString()
    override fun toString(): String = id
}

/** The path of the stack around a page. Adding pushes, removing the last one goes back. Null outside of a stack. */
val LocalNavigationPath = compositionLocalOf<SnapshotStateList<Any>?> { null }

/** `dismiss()` of a page on a stack. */
fun SnapshotStateList<Any>.pop() {
    removeLastOrNull()
}

/** One place on the stack. Two equal routes at two heights are two pages. */
private data class StackEntry(val height: Int, val route: Any)

/**
 * `NavigationStack(path:)`: [root] with the pages of [path] on it.
 *
 * iOS draws the change itself: the new page comes from the right, the one below
 * moves along by a third, and on the way back both follow the finger. How long
 * it takes stands in no source; the spring is close to it, not measured.
 */
@Composable
fun NavigationStack(path: SnapshotStateList<Any>, modifier: Modifier = Modifier, root: @Composable () -> Unit, destination: @Composable (Any) -> Unit) {
    val spec = if (LocalAccessibilityReduceMotion.current) snap<IntOffset>() else pageAnimation
    CompositionLocalProvider(LocalNavigationPath provides path) {
        NavDisplay(
            backStack = listOf(StackEntry(0, Unit)) + path.mapIndexed { index, route -> StackEntry(index + 1, route) },
            modifier = modifier,
            onBack = { path.pop() },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
            transitionSpec = { push(spec) },
            popTransitionSpec = { pop(spec) },
            predictivePopTransitionSpec = { pop(spec) },
            entryProvider = { entry ->
                NavEntry(entry, contentKey = "${entry.height} ${entry.route}") {
                    when (val route = entry.route) {
                        Unit -> root()
                        is PushedPage -> route.content()
                        else -> destination(route)
                    }
                }
            },
        )
    }
}

private val pageAnimation: FiniteAnimationSpec<IntOffset> = swiftUISpring(response = 0.4, dampingFraction = 1.0, visibilityThreshold = IntOffset(1, 1))

private fun push(spec: FiniteAnimationSpec<IntOffset>): ContentTransform =
    slideInHorizontally(spec) { it } togetherWith slideOutHorizontally(spec) { -it / 3 }

/** The page that leaves lies on top of the one that comes back. */
private fun pop(spec: FiniteAnimationSpec<IntOffset>): ContentTransform =
    ContentTransform(slideInHorizontally(spec) { -it / 3 }, slideOutHorizontally(spec) { it }, targetContentZIndex = -1f)

private class PageModel(val store: Any) : ViewModel()

/** `@State var store`: made once for a page and kept as long as the page is on the stack, also while another one covers it. */
@Composable
@Suppress("UNCHECKED_CAST")
fun <Store : Any> rememberPageStore(key: String, create: () -> Store): Store = viewModel(key = key) { PageModel(create()) }.store as Store
