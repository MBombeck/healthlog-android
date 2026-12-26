package dev.healthlog.android.screens.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.WorkoutsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/** The line over both lists. It counts what the server has, not what is loaded: "50 of 730 workouts" until all of them are here. */
object WorkoutsListSummary {
    fun headerText(loaded: Int, total: Int?): String =
        if (total == null || loaded >= total) localized("insights.workoutsCount %lld", total ?: loaded) else localized("workouts.count.partial %lld %lld", loaded, total)

    /** Says "loaded", so the smaller number does not pass for the whole. */
    fun headerAccessibilityLabel(loaded: Int, total: Int?): String =
        if (total == null || loaded >= total) headerText(loaded, total) else localized("workouts.count.partial.a11y %lld %lld", loaded, total)

    fun headerText(`for`: WorkoutsStore): String = headerText(loaded = `for`.workouts.size, total = `for`.meta?.total)

    fun headerAccessibilityLabel(`for`: WorkoutsStore): String = headerAccessibilityLabel(loaded = `for`.workouts.size, total = `for`.meta?.total)
}

/** What the end of a list shows. */
enum class WorkoutsPagingFooterState {
    /** Nothing is loaded yet. */
    hidden,

    /** More is on its way. */
    loading,

    /** The last page did not come. */
    failed,

    /** Every row is here. */
    end,
    ;

    companion object {
        fun resolve(hasLoadedPage: Boolean, hasMorePages: Boolean, hasPageError: Boolean): WorkoutsPagingFooterState = when {
            !hasLoadedPage -> hidden
            hasPageError -> failed
            hasMorePages -> loading
            else -> end
        }

        fun resolve(store: WorkoutsStore): WorkoutsPagingFooterState =
            resolve(hasLoadedPage = store.meta != null && store.workouts.isNotEmpty(), hasMorePages = store.hasMorePages, hasPageError = store.loadMoreError != null)
    }
}

/** The end of both lists. The page decides when the next one is asked for. */
@Composable
fun WorkoutsPagingFooter(store: WorkoutsStore) {
    when (WorkoutsPagingFooterState.resolve(store)) {
        WorkoutsPagingFooterState.hidden, WorkoutsPagingFooterState.end -> Unit
        WorkoutsPagingFooterState.loading -> Row(
            Modifier.fillMaxWidth().padding(vertical = HLSpace.md).testTag("workouts.paging.loading").semantics(mergeDescendants = true) {},
            Arrangement.spacedBy(HLSpace.sm, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            ProgressView()
            Text(localizedString("workouts.paging.loading"), HLTextRole.rowStatus)
        }
        WorkoutsPagingFooterState.failed -> Column(
            Modifier.fillMaxWidth().padding(vertical = HLSpace.md),
            Arrangement.spacedBy(HLSpace.sm),
            Alignment.CenterHorizontally,
        ) {
            Text(localizedString("workouts.paging.failed"), HLTextRole.rowStatus, multilineTextAlignment = TextAlign.Center)
            HLButton(HLControlWord.retry.text, Modifier.testTag("workouts.paging.retry"), systemImage = "arrow.clockwise", variant = HLButton.Variant.secondary) { Task { store.retryNextPage() } }
        }
    }
}
