package dev.healthlog.android.repositories

import dev.healthlog.android.cache.BerlinDayKey
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileTimeZoneBox

/** `catch let HLError.server(status, _, _) where status == 404 …`: a server without the route, or with the area switched off, has nothing to say. */
internal suspend fun <T : Any> absentOn(vararg statuses: Int, fetch: suspend () -> T): T? = try {
    fetch()
} catch (error: HLError.Server) {
    if (error.refuses(*statuses) || (404 in statuses && error.hasNoRoute)) null else throw error
}

/** The day in the key of what the server writes once a day. */
internal fun cacheDay(): String = BerlinDayKey.string(timeZone = ProfileTimeZoneBox.shared.current)
