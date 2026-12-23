package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant

object AccountDeletionWire {
    /** `meta.errorCode` of a sign-in to an account that is locked for deletion. */
    const val deletionPendingCode = "auth.account.deletion_pending"

    /** Null for anything that is no ISO 8601 instant, never a guess. */
    fun date(raw: String?): Instant? = raw?.trimmingWhitespaces()?.ifEmpty { null }?.let(::iso8601WithFractional)
}

object AccountDeletionCopy {
    fun dateText(date: Instant): String =
        LocaleFormats.current.date(date, "dMMMy", AppLanguage.current.formattingLocale, HLClock.zone())

    /** Sign-in refused because the account is locked for deletion. */
    fun signInRefusal(purgeAt: Instant?): String =
        if (purgeAt == null) localized("account.deletionPending.signIn.noDate") else localized("account.deletionPending.signIn %@", dateText(purgeAt))
}

// omitted: AccountDeletionReceipt, DataWipeReceipt, AccountDeletionPolicy, scheduledPurgeAt, restorableUntil, parse, copyFailedCode, dataDate, graceWindowMinimumServerVersion, serverHasGraceWindow, immediate, graceWindow, resolve, initial, isImmediate, finalDate, receiptMessage, deleteFinalLine, resetFinalLine, wipeSuccessMessage: deleting the account and its data comes with the settings package
