package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

object HLAfter {
    /** Milliseconds. A slow answer does not hold the rest of the page back for longer. */
    const val limit = 2_000L
}

/**
 * What stands below a section that is still being asked for. The two appear
 * together: a section that came later would push a row away from under the
 * finger that is about to touch it. Shown once, [content] stays.
 */
@Composable
fun HLAfter(isAnswered: Boolean, content: @Composable () -> Unit) {
    var isShown by remember { mutableStateOf(isAnswered) }
    LaunchedEffect(isAnswered) {
        if (!isAnswered) delay(HLAfter.limit)
        isShown = true
    }
    if (isShown || isAnswered) content() else HLCard { HLBlockLoading(rows = 2) }
}
