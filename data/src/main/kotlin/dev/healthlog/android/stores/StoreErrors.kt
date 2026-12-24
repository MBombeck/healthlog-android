package dev.healthlog.android.stores

import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CancellationException

/** `do { … } catch let err as HLError { error = err } catch { error = .unknown(…) }`, as nearly every store ends its requests. */
internal suspend fun reporting(report: (HLError) -> Unit, body: suspend () -> Unit) {
    try {
        body()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        report(error as? HLError ?: HLError.Unknown(error.toString()))
    }
}
