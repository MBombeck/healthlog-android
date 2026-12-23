package dev.healthlog.android.util

import kotlinx.coroutines.Job

/**
 * Waits for [Job] until it is done or the caller is cancelled. The job itself
 * goes on either way: a pass with a budget may start a reload, it does not own it.
 */
object OwnedReloadWait {
    suspend fun untilDoneOrCancelled(task: Job) = task.join()
}

// omitted: Gate, park, open: they make a wait end with its caller, which `join()` does by itself
// omitted: opened, parked: fields of Gate
