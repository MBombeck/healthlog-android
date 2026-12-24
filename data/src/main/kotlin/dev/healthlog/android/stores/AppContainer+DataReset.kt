package dev.healthlog.android.stores

/** The account stays, so what belongs to it and not to its data stays with it. */
private fun survivesDataReset(clearable: LogoutClearable): Boolean =
    clearable is DisclaimerAckStore || clearable is MfaEnrollmentGateStore || clearable is SessionsStore

/** After the server deleted the data: everything this device still holds of it goes too, the unsent writes included. */
suspend fun AppContainer.wipeLocalDataAfterServerReset() {
    swr.invalidateAll()
    insightsTargetsRepo.invalidateCache()
    overview.invalidateCaches()
    moodTagCatalogRepo.invalidateCache()
    api.purgeCachedResponses()
    outbox.clearAll()
    // A file that still waits would come back into the empty record.
    bodyData.documentUploads.clear()
    medicationVisibilityStore.wipeSelection()
    logoutClearables.filterNot(::survivesDataReset).forEach { it.clearOnLogout() }
    // The doses noted on this device are data as well, and what is planned to ring for them.
    resolvedDoseLedger.clear()
    externalTakeLog.clear()
    localReminders?.clear()
}

// omitted: rearmHealthUploadsAfterReset: sending the health data again, with the sync module
