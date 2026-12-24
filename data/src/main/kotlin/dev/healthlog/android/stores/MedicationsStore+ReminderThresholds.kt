package dev.healthlog.android.stores

import dev.healthlog.android.repositories.refreshReminderThresholds
import dev.healthlog.android.services.AuthenticatedSessionLease
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The order of the list, and beside it from when on a dose is late. The repository asks for that once in six hours at most. */
internal suspend fun MedicationsStore.fetchListLayoutAndThresholds(sessionLease: AuthenticatedSessionLease): Unit = coroutineScope {
    launch { repo.refreshReminderThresholds() }
    fetchListLayout(sessionLease)
}
