package dev.healthlog.android.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val mainActor = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/**
 * Swift's `Task { }` started on the main actor: it belongs to nobody, so it
 * goes on when the page that started it is gone. `rememberCoroutineScope()`
 * would cancel it there, and a dose marked just before going back would be lost.
 *
 * As in Swift the operation never starts before the caller has finished, which
 * is why this is `Dispatchers.Main` and not `Main.immediate`: code that stores
 * the returned job and clears it at the end of the operation relies on it.
 *
 * For `.task { }` and `.task(id:)` use `LaunchedEffect`, which does end with the page.
 */
@Suppress("FunctionName")
fun Task(operation: suspend CoroutineScope.() -> Unit): Job = mainActor.launch(DataChangeEpoch.taskLocals(), block = operation)

/**
 * Swift's `try?`. Lets a cancellation through: swallowing it would keep a
 * cancelled coroutine running.
 */
inline fun <T> tryOrNull(body: () -> T): T? = try {
    body()
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (_: Exception) {
    null
}

/**
 * `Result { try await … }`: the value or the error, to be looked at later.
 * Lets a cancellation through, which `runCatching` would keep.
 */
inline fun <T> resultOf(body: () -> T): Result<T> = try {
    Result.success(body())
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (failure: Exception) {
    Result.failure(failure)
}
