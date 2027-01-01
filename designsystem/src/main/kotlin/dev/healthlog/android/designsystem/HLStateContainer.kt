package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.util.Task

/** The four states of content that is loaded. */
sealed interface HLLoadPhase {
    /** First load with nothing to show yet. */
    data object Loading : HLLoadPhase

    /** Loaded, and there is nothing. */
    data object Empty : HLLoadPhase

    /** The load failed and nothing stored can stand in. Two errors are equal whatever they repeat: the same is shown. */
    class Error(val retry: suspend () -> Unit) : HLLoadPhase {
        override fun equals(other: Any?): Boolean = other is Error
        override fun hashCode(): Int = Error::class.hashCode()
    }

    /** Loaded with content. */
    data object Loaded : HLLoadPhase
}

/** The published measures of the empty and the failed state. */
object HLStateLayout {
    /** Share of the visible height the lockup is centred in: the optical centre, with room for a header above it. */
    const val freeAreaShare = 0.75f
}

/** Where a state container stands. */
enum class HLStatePlacement {
    /** On a page: empty and failed states are centred in the free area. */
    page,

    /** As rows of a list: the caller's rows pass through unchanged. */
    rows,
}

/**
 * Shows the loading, empty, failed or loaded form of some content, inside the
 * scrolling root of a screen. Only the block of the current state runs. What
 * comes after a wait comes up softly, see [HlArrival].
 */
@Composable
fun HLStateContainer(
    phase: HLLoadPhase,
    skeleton: @Composable () -> Unit,
    empty: @Composable () -> Unit,
    placement: HLStatePlacement = HLStatePlacement.page,
    content: @Composable () -> Unit,
) {
    var hasWaited by remember { mutableStateOf(phase == HLLoadPhase.Loading) }
    if (phase == HLLoadPhase.Loading) {
        SideEffect { hasWaited = true }
        return skeleton()
    }
    HlArrival(afterWaiting = hasWaited) {
        when (phase) {
            HLLoadPhase.Loading -> Unit
            HLLoadPhase.Empty -> if (placement == HLStatePlacement.page) HlStateFreeArea { empty() } else empty()
            is HLLoadPhase.Error -> if (placement == HLStatePlacement.page) HlStateFreeArea { HLErrorState(phase.retry) } else HLAsyncListErrorRow(phase.retry)
            HLLoadPhase.Loaded -> content()
        }
    }
}

/** `.hlStateFreeArea()`: holds a lockup in the middle of the free area, so an empty page does not leave two thirds of it blank. */
@Composable
fun HlStateFreeArea(lockup: @Composable () -> Unit) {
    val visible = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val safeArea = LocalSafeAreaInsets.current
    val length = visible - safeArea.calculateTopPadding() - safeArea.calculateBottomPadding()
    Box(Modifier.fillMaxWidth().heightIn(min = length * HLStateLayout.freeAreaShare), contentAlignment = Alignment.Center) { Arriving(Modifier) { lockup() } }
}

/** The one form of "this could not be loaded": symbol, title, one sentence and the button that tries again, unless nothing can be repeated. */
@Composable
fun HLErrorState(retry: (suspend () -> Unit)?, modifier: Modifier = Modifier, message: String = localizedString("async.list.error.subtitle")) = HLEmptyState(
    icon = "exclamationmark.triangle",
    title = localizedString("async.list.error.title"),
    modifier = modifier,
    message = message,
    actions = if (retry == null) {
        null
    } else {
        {
            HLButton(HLControlWord.retry.text, Modifier.testTag("async.list.error.retry"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary) {
                Task { retry() }
            }
        }
    },
)
