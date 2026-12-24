package dev.healthlog.android.screens.settings

import dev.healthlog.android.stores.SessionsStore
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import java.util.Locale

/** What "sign out everywhere" ends depends on the server. The words follow what it really does. */
object SignOutEverywhereCopy {
    fun confirmBody(store: SessionsStore): String = when {
        store.endsConnectionsAndLinks && store.keepShareLinks -> "sessions.signOutAll.everything.keepLinks.confirmBody"
        store.endsConnectionsAndLinks -> "sessions.signOutAll.everything.confirmBody"
        store.sparesThisDevice -> "sessions.signOutAll.else.confirmBody"
        else -> "sessions.signOutAll.confirmBody"
    }.let { localized(it) }

    fun footer(store: SessionsStore): String = when {
        store.endsConnectionsAndLinks -> "sessions.signOutAll.everything.footer"
        store.sparesThisDevice -> "sessions.signOutAll.else.footer"
        else -> "sessions.signOutAll.footer"
    }.let { localized(it) }

    fun doneBody(store: SessionsStore): String {
        if (store.endsConnectionsAndLinks) {
            val linksEnded = (store.lastRevokeOthersResult?.shareLinksRevoked ?: 0) > 0 || !store.keepShareLinks
            return localized(if (linksEnded) "sessions.signOutAll.everything.doneBody" else "sessions.signOutAll.everything.keepLinks.doneBody")
        }
        return localized(if (store.sparesThisDevice) "sessions.signOutAll.else.doneBody" else "sessions.signOutAll.doneBody")
    }

    /** With the names of the people whose access stayed. */
    fun doneMessage(store: SessionsStore): String {
        val names = store.keptGrantNames
        if (names.isEmpty()) return doneBody(store)
        return doneBody(store) + "\n\n" + localized("sessions.signOutAll.grantsKept %@", LocaleFormats.current.list(names, Locale.getDefault()))
    }
}
