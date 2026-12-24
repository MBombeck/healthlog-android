package dev.healthlog.android.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.OnChange

/**
 * `.hlFreshTask(id:within:_:)`: `.task(id:)` for a load. It runs when the view
 * first appears and whenever [id] changes, but not again because the view came
 * back on screen shortly after the load arrived ([LoadFreshness]).
 *
 * [action] returns whether the load arrived. One that did not is asked again
 * when the view next appears, and at once when the network returns.
 *
 * A covered page leaves the composition here and stays on iOS, so a page that
 * can be covered keeps its [freshness] beside its store.
 */
@Composable
fun HlFreshTask(
    id: Any = 0,
    freshness: LoadFreshness = remember { LoadFreshness() },
    within: Double = LoadFreshness.returnInterval,
    /** The load goes on when the page is left; coming back waits for it instead of asking again. */
    outlivesView: Boolean = false,
    action: suspend () -> Boolean,
) {
    var networkRetry by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(action)
    val key = id.toString()
    LaunchedEffect(id, networkRetry) {
        // Only the load of the current key stands: a key that changed away and back loads again.
        freshness.keepOnly(key)
        if (outlivesView) freshness.runOutlivingView(key, within) { current() } else freshness.run(key, within) { current() }
    }
    // The view stays on screen, so no new appearance would ask again.
    OnChange(NetworkReturn.shared.count) { _, _ -> if (freshness.isOpen(key)) networkRetry += 1 }
}

// omitted: HLFreshTask, Run, body, freshness, networkRetry, hlFreshTask: HlFreshTask is the modifier and its state in one
