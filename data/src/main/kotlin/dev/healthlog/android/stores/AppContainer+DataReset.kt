package dev.healthlog.android.stores

/** The account stays, so what belongs to it and not to its data stays with it. */
private fun survivesDataReset(clearable: LogoutClearable): Boolean =
    clearable is DisclaimerAckStore || clearable is MfaEnrollmentGateStore || clearable is SessionsStore

/** After the server deleted the data: everything this device still holds of it goes too, the unsent writes included. */
suspend fun AppContainer.wipeLocalDataAfterServerReset() {
    swr.invalidateAll()
    api.purgeCachedResponses()
    outbox.clearAll()
    medicationVisibilityStore.wipeSelection()
    logoutClearables.filterNot(::survivesDataReset).forEach { it.clearOnLogout() }
    // The doses noted on this device are data as well.
    resolvedDoseLedger.clear()
}

// omitted: rearmHealthUploadsAfterReset: sending the health data again, with the sync module
