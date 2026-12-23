package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

private class Previous<T>(var value: T)

/**
 * `.onChange(of:)`: runs when [value] differs from what it was, never for the
 * first value. A bare `LaunchedEffect(value)` would also run when the page
 * opens. Also carries `.sensoryFeedback(_:trigger:)`.
 */
@Composable
fun <T> OnChange(value: T, action: suspend (old: T, new: T) -> Unit) {
    val previous = remember { Previous(value) }
    LaunchedEffect(value) {
        val old = previous.value
        if (old == value) return@LaunchedEffect
        previous.value = value
        action(old, value)
    }
}
