package dev.healthlog.android.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Swift's `task.value`: waits on even when the one who waits is cancelled.
 *
 * When the task itself was cancelled, `await()` would throw a cancellation
 * into a caller that is not cancelled at all and end it without a word. Here
 * it is the error it is on iOS.
 */
suspend fun <T> Deferred<T>.value(): T = withContext(NonCancellable) {
    try {
        await()
    } catch (_: CancellationException) {
        throw HLError.Canceled
    }
}
