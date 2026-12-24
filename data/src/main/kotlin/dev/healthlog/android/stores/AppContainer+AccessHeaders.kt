package dev.healthlog.android.stores

import dev.healthlog.android.util.ServerAccessHeader
import dev.healthlog.android.util.ServerAccessHeaders

/** Stores the headers for the proxy in front of the server and sends them from the next request on. */
suspend fun AppContainer.saveAccessHeaders(headers: List<ServerAccessHeader>): List<ServerAccessHeader> {
    val stored = ServerAccessHeaders.save(headers, keychain = keychain)
    environment = environment.replacingStoredAccessHeaders(stored)
    api.setAccessHeaders(stored)
    return stored
}
