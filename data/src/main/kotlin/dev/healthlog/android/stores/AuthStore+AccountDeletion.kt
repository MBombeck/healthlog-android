package dev.healthlog.android.stores

import dev.healthlog.android.models.AccountDeletionPolicy
import dev.healthlog.android.services.accountDeletionGraceDays

/** What the page promises before anyone agrees to it. The server's own number, else what its version is known to do. */
suspend fun AuthStore.accountDeletionPolicy(): AccountDeletionPolicy = auth.accountDeletionGraceDays()
    ?.let { AccountDeletionPolicy.resolve(serverHasGraceWindow = true, graceDays = it) }
    ?: AccountDeletionPolicy.initial(defaults)
