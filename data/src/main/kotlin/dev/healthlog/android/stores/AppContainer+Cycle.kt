package dev.healthlog.android.stores

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A period that waited in the outbox has reached the server: the calendar is read again. */
internal suspend fun CycleStore.followBoundaryReplays() = repository.attachBoundaryReplaySink { withContext(Dispatchers.Main) { load() } }
// omitted: makeCycle: the container builds the gate and the store in two lines
