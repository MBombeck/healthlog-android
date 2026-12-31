package dev.healthlog.android.designsystem

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.PathEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.unveilIn
import androidx.compose.animation.veilOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.ViewModelStoreProvider
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreProvider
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

/**
 * Whether the page this is read on lies on top of its stack. One that is on its way out, or gone while its request was
 * still running, must not take the page along that came after it.
 */
internal val LocalIsTopPage = compositionLocalOf<() -> Boolean> { { true } }

/** One page back. Does nothing at the root. */
fun SnapshotStateList<Any>.pop() {
    if (isNotEmpty()) removeAt(lastIndex)
}

/** One place on the stack. Two equal routes at two heights are two pages. */
private data class StackEntry(val height: Int, val route: Any)

private object Root {
    override fun toString() = "root"
}

/**
 * `NavigationStack(path:)`: [root] with the pages of [path] on it.
 *
 * A new page comes in from the right over the old one, which moves a third of
 * the way with it and darkens. The system's back gesture leads the same motion
 * by the finger. A page keeps what it remembers with `rememberSaveable` and
 * [rememberPageStore] while another one covers it.
 */
@Composable
fun NavigationStack(path: SnapshotStateList<Any>, modifier: Modifier = Modifier, root: @Composable () -> Unit, destination: @Composable (Any) -> Unit) {
    // The entries outlive a recomposition, what they draw must not grow old.
    val currentRoot by rememberUpdatedState(root)
    val currentDestination by rememberUpdatedState(destination)
    val kept = LocalPageStores.current
    CompositionLocalProvider(LocalNavigationPath provides path) {
        NavDisplay(
            backStack = listOf(StackEntry(0, Root)) + path.mapIndexed { index, route -> StackEntry(index + 1, route) },
            modifier = modifier,
            onBack = { path.pop() },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator<StackEntry>(),
                if (kept != null) rememberViewModelStoreNavEntryDecorator<StackEntry>(kept) else rememberViewModelStoreNavEntryDecorator<StackEntry>(),
            ),
            transitionSpec = { NavigationMotion.push() },
            popTransitionSpec = { NavigationMotion.pop(NavigationMotion.easing) },
            predictivePopTransitionSpec = { NavigationMotion.pop(LinearEasing) },
            entryProvider = { entry ->
                NavEntry(entry, contentKey = "${entry.height} ${entry.route}") {
                    // Equal and not the same, as the key of the entry has it. A page without a route has one of its own.
                    val isTop = { path.size == entry.height && (entry.route === Root || path.last() == entry.route) }
                    // `dismiss()` of a page. A second tap during its way out must not take the page below along.
                    CompositionLocalProvider(LocalIsTopPage provides isTop, LocalDismiss provides { if (isTop()) path.pop() }) {
                        when (val route = entry.route) {
                            Root -> currentRoot()
                            is PushedPage -> route.content()
                            else -> currentDestination(route)
                        }
                    }
                }
            },
        )
    }
}

/** Where a stack keeps the stores of its pages while its tab is not in front. Null: they go with the stack. */
internal val LocalPageStores = compositionLocalOf<ViewModelStoreProvider?> { null }

/**
 * The page of the chosen tab. The others leave the composition, as `onDisappear`
 * says on iOS, but keep their stack, what was typed and how far it was scrolled.
 */
@Composable
fun <Value : Any> TabPages(tabs: List<Value>, selection: Value, content: @Composable (Value) -> Unit) {
    val states = rememberSaveableStateHolder()
    val stores = tabs.associateWith { tab -> key(tab) { rememberViewModelStoreProvider(key = "tab $tab") } }
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val change = remember { TabChange(selection) }
    if (change.to != selection) change.begin(selection, zooms = HLZoomTransitionRule.zooms(reduceMotion))
    LaunchedEffect(selection) { change.run(if (change.source == null) UnmeasuredMotion.tab() else UnmeasuredMotion.push(), jumps = reduceMotion) }
    // What a page grows out of stays below it on the way.
    val below = change.from.takeIf { change.source != null && change.isRunning }
    for (tab in listOfNotNull(below, selection)) key(tab) {
        val isBelow = tab == below
        CompositionLocalProvider(LocalPageStores provides stores[tab]) {
            Box(
                Modifier
                    .then(if (isBelow) Modifier.clearAndSetSemantics {} else Modifier)
                    .graphicsLayer {
                        val source = change.source
                        when {
                            isBelow || !change.isRunning -> {}
                            source == null -> alpha = change.shown
                            else -> {
                                clip = true
                                growsFrom(source, change.shown, left = 0f, top = 0f, corners = 0.dp to 0.dp)
                            }
                        }
                    }
                    .then(if (change.isRunning && !isBelow) Modifier.background(HLSurface.primary) else Modifier),
                propagateMinConstraints = true,
            ) { states.SaveableStateProvider("$tab") { content(tab) } }
        }
    }
}

/** How the page of another tab comes: it fades in where it stands, or grows out of the tile that led to it. The first page is simply there. */
private class TabChange<Value : Any>(first: Value) {
    var from: Value? = null
        private set
    var to: Value = first
        private set

    /** Where the tile stood when it was touched. */
    var source: Rect? = null
        private set
    var shown by mutableFloatStateOf(1f)
        private set
    var isRunning by mutableStateOf(false)
        private set

    fun begin(next: Value, zooms: Boolean) {
        from = to
        to = next
        source = if (zooms) TouchedSource.take(HLZoomTransitionRule.tile)?.bounds else null
        shown = 0f
        isRunning = true
    }

    suspend fun run(spec: AnimationSpec<Float>, jumps: Boolean) {
        if (!isRunning) return
        if (!jumps) animate(0f, 1f, animationSpec = spec) { value, _ -> shown = value }
        shown = 1f
        isRunning = false
    }
}

/** The page change of iOS. UIKit draws it, so no number stands in the Swift source. */
internal object NavigationMotion {
    /** Milliseconds. */
    const val duration = 500

    /** The page below moves this part of the width. */
    const val parallax = 1f / 3

    /**
     * Fast off the mark with a long run out: two cubic curves that meet at
     * (0.198, 0.541). The numbers are those of Flutter's
     * `Curves.fastEaseInToSlowEaseOut`, which its authors fitted to the page
     * change of UIKit.
     */
    val easing: Easing by lazy {
        PathEasing(
            Path().apply {
                moveTo(0f, 0f)
                cubicTo(0.056f, 0.024f, 0.108f, 0.3085f, 0.198f, 0.541f)
                cubicTo(0.3655f, 1f, 0.5465f, 0.989f, 1f, 1f)
            },
        )
    }

    fun push() = ContentTransform(
        targetContentEnter = slideInHorizontally(tween(duration, easing = easing)) { it },
        initialContentExit = slideOutHorizontally(tween(duration, easing = easing)) { -(it * parallax).toInt() } + veilOut(tween(duration, easing = easing), UnmeasuredMotion.pageShade),
        sizeTransform = null,
    )

    fun pop(easing: Easing) = ContentTransform(
        targetContentEnter = slideInHorizontally(tween(duration, easing = easing)) { -(it * parallax).toInt() } + unveilIn(tween(duration, easing = easing), UnmeasuredMotion.pageShade),
        initialContentExit = slideOutHorizontally(tween(duration, easing = easing)) { it },
        sizeTransform = null,
    )
}

private class PageModel(val store: Any) : ViewModel()

/** `@State var store`: made once for a page and kept as long as the page is on the stack, also while another one covers it. */
@Composable
@Suppress("UNCHECKED_CAST")
fun <Store : Any> rememberPageStore(key: String, create: () -> Store): Store = viewModel(key = key) { PageModel(create()) }.store as Store
