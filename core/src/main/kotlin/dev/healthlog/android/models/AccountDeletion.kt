package dev.healthlog.android.models

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.jsonObject
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.stringValue
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant
import kotlinx.serialization.json.JsonObject

object AccountDeletionWire {
    /** `meta.errorCode` of a sign-in to an account that is locked for deletion. */
    const val deletionPendingCode = "auth.account.deletion_pending"

    /** The server could not write the copy it keeps for the way back, so it deleted nothing. */
    const val copyFailedCode = "data_wipe.copy_failed"
    const val graceWindowMinimumServerVersion = "1.46.0"

    /** Null for anything that is no ISO 8601 instant, never a guess. */
    fun date(raw: String?): Instant? = raw?.trimmingWhitespaces()?.ifEmpty { null }?.let(::iso8601WithFractional)

    /** One date of an answer, with or without the frame around it. */
    fun dataDate(named: String, `in`: ByteArray): Instant? {
        val root = jsonObject(with = `in`) ?: return null
        return date(((root["data"] as? JsonObject) ?: root)[named].stringValue)
    }

    fun serverHasGraceWindow(defaults: UserDefaults = UserDefaults.standard): Boolean =
        KnownServerVersion.isAtLeast(graceWindowMinimumServerVersion, defaults = defaults)
}

/** When the account is erased. Null: it is gone already. */
data class AccountDeletionReceipt(val scheduledPurgeAt: Instant?) {
    companion object {
        fun parse(body: ByteArray) = AccountDeletionReceipt(AccountDeletionWire.dataDate("scheduledPurgeAt", body))
    }
}

/** Until when the deleted data can be brought back. */
data class DataWipeReceipt(val restorableUntil: Instant?) {
    companion object {
        fun parse(body: ByteArray) = DataWipeReceipt(AccountDeletionWire.dataDate("restorableUntil", body))
    }
}

/** What the server does with an account that is deleted: gone at once, or locked first. */
sealed interface AccountDeletionPolicy {
    data object Immediate : AccountDeletionPolicy
    data class GraceWindow(val days: Int?) : AccountDeletionPolicy

    val isImmediate: Boolean
        get() = this == Immediate

    fun finalDate(from: Instant, calendar: Calendar = Calendar.current): Instant? =
        (this as? GraceWindow)?.days?.let { calendar.dateByAddingDays(it, to = from) }

    companion object {
        fun resolve(serverHasGraceWindow: Boolean, graceDays: Int?): AccountDeletionPolicy =
            if (!serverHasGraceWindow || graceDays == 0) Immediate else GraceWindow(graceDays)

        /** Before the server has said how many days. */
        fun initial(defaults: UserDefaults = UserDefaults.standard): AccountDeletionPolicy =
            resolve(serverHasGraceWindow = AccountDeletionWire.serverHasGraceWindow(defaults), graceDays = null)
    }
}

object AccountDeletionCopy {
    fun dateText(date: Instant): String =
        LocaleFormats.current.date(date, "dMMMy", AppLanguage.current.formattingLocale, HLClock.zone())

    /** Sign-in refused because the account is locked for deletion. */
    fun signInRefusal(purgeAt: Instant?): String =
        if (purgeAt == null) localized("account.deletionPending.signIn.noDate") else localized("account.deletionPending.signIn %@", dateText(purgeAt))

    /** Read once on the sign-in page after the account is gone from this device. */
    fun receiptMessage(receipt: AccountDeletionReceipt): String =
        receipt.scheduledPurgeAt?.let { localized("account.deleted.receipt.scheduled %@", dateText(it)) } ?: localized("account.deleted.receipt.now")

    fun deleteFinalLine(policy: AccountDeletionPolicy, now: Instant = HLClock.now()): String = when (policy) {
        is AccountDeletionPolicy.Immediate -> localized("This action cannot be undone.")
        is AccountDeletionPolicy.GraceWindow ->
            policy.finalDate(from = now)?.let { localized("deleteAccount.grace.date %@", dateText(it)) } ?: localized("deleteAccount.grace.unknown")
    }

    fun resetFinalLine(policy: AccountDeletionPolicy, now: Instant = HLClock.now()): String = when (policy) {
        is AccountDeletionPolicy.Immediate -> localized("resetData.explain.bullet.irreversible")
        is AccountDeletionPolicy.GraceWindow ->
            policy.finalDate(from = now)?.let { localized("resetData.grace.date %@", dateText(it)) } ?: localized("resetData.grace.unknown")
    }

    fun wipeSuccessMessage(receipt: DataWipeReceipt): String =
        receipt.restorableUntil?.let { localized("resetData.success.restorable %@", dateText(it)) } ?: localized("resetData.success.body")
}
