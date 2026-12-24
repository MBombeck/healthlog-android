package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/** The name the lists use for [HLLoadPhase]. */
typealias HLAsyncListPhase = HLLoadPhase

// omitted: HLAsyncListStyle, insetGrouped, plain, listStyle, styledList: a list is drawn by HLForm, in its one style
// inlined: rootList: a list is drawn by HLForm, in its one style
// omitted: rootContainerKind: guards a test of the iOS list
// omitted: refresh, loading, phase, content, empty: parameters below

/** A list with its loading, empty and failed state inside the same root, so a large title binds to it once. */
@Composable
fun HLAsyncListScreen(
    phase: HLAsyncListPhase,
    modifier: Modifier = Modifier,
    refresh: (suspend () -> Unit)? = null,
    loading: @Composable () -> Unit = { HLAsyncListSkeletonRows() },
    empty: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    val list = @Composable { HLForm(modifier) { HLStateContainer(phase, skeleton = loading, empty = empty, placement = HLStatePlacement.rows, content = content) } }
    if (refresh == null) list() else HlPullToRefresh(action = refresh, content = list)
}

/** The failed state as a row, without the surface of one: distinct from a list that is empty. */
@Composable
internal fun HLAsyncListErrorRow(retry: (suspend () -> Unit)?) = HLErrorState(retry)

/** Rows of a list that is on its way. */
@Composable
fun HLAsyncListSkeletonRows(modifier: Modifier = Modifier, rowCount: Int = 6) {
    val loading = localizedString("Loading")
    Section(modifier.clearAndSetSemantics { contentDescription = loading }) {
        repeat(rowCount) {
            HLSkeletonRow(Modifier.padding(vertical = HLSpace.xxs))
        }
    }
}

/** The silhouette of one row: a title over a line, a value at the end. */
@Composable
fun HLSkeletonRow(modifier: Modifier = Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLSkeleton(HLSkeleton.Shape.capsule, width = 160.dp, height = 16.dp)
        HLSkeleton(HLSkeleton.Shape.capsule, width = 100.dp, height = 12.dp)
    }
    HLSkeleton(HLSkeleton.Shape.capsule, width = 56.dp, height = 16.dp)
}
