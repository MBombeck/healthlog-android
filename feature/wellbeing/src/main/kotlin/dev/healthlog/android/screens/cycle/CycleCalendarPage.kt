package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.appendingPathComponent

/**
 * The cycle in the calendar of the phone. The server hands the address of the
 * calendar out to a signed-in browser only, so the app leads to the cycle
 * settings there and keeps no switch of its own.
 */
object CycleCalendarPage {
    /** `<server>/cycle?tab=settings`, on the own record only: the page in the browser always shows the account that signed in there. */
    fun url(server: URL?, access: AccountAccess): URL? {
        if (server == null || access.active != null || access.recordKind != AccountRecordKind.self) return null
        return server.appendingPathComponent("cycle?tab=settings")
    }
}
