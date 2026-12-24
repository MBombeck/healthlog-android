package dev.healthlog.android.stores

import dev.healthlog.android.util.OutlivingLoads

/**
 * The end of the account for every read under way. First the loads and the shared
 * reads are ended, then the cache lets go of its own. Only once those loads have
 * ended are the caches of the repositories emptied: a read still running would
 * fill them again.
 */
internal suspend fun AppContainer.endReadsAndPurgeCaches() {
    OutlivingLoads.shared.cancelAll()
    api.cancelSharedReads()
    swr.invalidateAll()
    OutlivingLoads.shared.settle()
    insightsTargetsRepo.invalidateCache()
    overview.invalidateCaches()
    // Holds the names of tags a person made.
    moodTagCatalogRepo.invalidateCache()
}
