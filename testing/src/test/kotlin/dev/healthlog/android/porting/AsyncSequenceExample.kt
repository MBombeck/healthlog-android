package dev.healthlog.android.porting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile

// region stream
sealed interface SWRState<out T> {
    data object Empty : SWRState<Nothing>
    data class Cached<out T>(val value: T) : SWRState<T>
    data class Fresh<out T>(val value: T) : SWRState<T>
    data class Failed<out T>(val error: String, val lastKnown: T?) : SWRState<T>
}

fun <T : Any> observe(cached: suspend () -> T?, fetch: suspend () -> T): Flow<SWRState<T>> = flow {
    val known = cached()
    emit(if (known != null) SWRState.Cached(known) else SWRState.Empty)
    val state = try {
        SWRState.Fresh(fetch())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        SWRState.Failed(error.message.orEmpty(), lastKnown = known)
    }
    emit(state)
}
// endregion

// region for-await
class MedicationsLoader(private val sessionIsCurrent: () -> Boolean) {
    var medications by mutableStateOf(emptyList<String>())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var mutationGeneration = 0L

    suspend fun load(medications: Flow<SWRState<List<String>>>, compliance: suspend () -> Unit) {
        val loadGeneration = mutationGeneration
        // async let: both run at once, and both are finished when this returns.
        coroutineScope {
            val medsStream = async { consumeMeds(medications, loadGeneration) }
            val complianceStream = async { compliance() }
            medsStream.await()
            complianceStream.await()
        }
    }

    private suspend fun consumeMeds(stream: Flow<SWRState<List<String>>>, loadGeneration: Long) {
        stream.takeWhile { state ->
            if (!sessionIsCurrent()) return@takeWhile false // return
            when (state) {
                is SWRState.Empty -> isLoading = true
                is SWRState.Cached -> {
                    if (mutationGeneration != loadGeneration) return@takeWhile true // continue
                    medications = state.value
                }
                is SWRState.Fresh -> {
                    isLoading = false
                    error = null
                    if (mutationGeneration != loadGeneration) return@takeWhile true
                    medications = state.value
                }
                is SWRState.Failed -> {
                    isLoading = false
                    error = state.error
                }
            }
            true
        }.collect()
    }
}
// endregion
