package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.safeServerInt
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

enum class AccountAccessStatus { absent, valid, invalid }

@Serializable(with = AccountAccessLevel.Serializer::class)
enum class AccountAccessLevel(override val rawValue: String) : RawRepresentable {
    read("read"),
    write("write"),
    manage("manage"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<AccountAccessLevel>(AccountAccessLevel.entries, unknownFallback = unknown)
}

@Serializable(with = AccountRecordKind.Serializer::class)
enum class AccountRecordKind(override val rawValue: String) : RawRepresentable {
    self("self"),
    shared("shared"),
    managed("managed"),
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<AccountRecordKind>(AccountRecordKind.entries, unknownFallback = unknown)
}

enum class AccountAccessSection(override val rawValue: String) : RawRepresentable {
    measurements("measurements"),
    medications("medications"),
    labs("labs"),
    profile("profile"),
    illness("illness"),
    mind("mind"),
    cycle("cycle"),
    documents("documents"),
}

/** All, none and some are three answers. Missing or broken is a fourth, which is refused and never taken for all. */
sealed interface AccountAccessSections {
    data object All : AccountAccessSections
    data object None : AccountAccessSections
    data class Subset(val sections: List<AccountAccessSection>) : AccountAccessSections
    data object Unavailable : AccountAccessSections

    fun contains(section: AccountAccessSection): Boolean = when (this) {
        is All -> true
        is None, is Unavailable -> false
        is Subset -> section in sections
    }
}

@Serializable(with = AccountAccessEntry.Serializer::class)
data class AccountAccessEntry(
    val accountId: String,
    val username: String,
    val displayName: String?,
    val fullName: String?,
    val level: AccountAccessLevel,
    val recordKind: AccountRecordKind,
    val sections: AccountAccessSections,
    /** What really counts, after the checks for a contradiction. */
    val canWrite: Boolean,
) {
    fun allows(section: AccountAccessSection, write: Boolean): Boolean {
        if (level == AccountAccessLevel.unknown || recordKind == AccountRecordKind.unknown || !sections.contains(section)) return false
        return !write || canWrite
    }

    fun allowsWholeRecord(write: Boolean): Boolean {
        if (level == AccountAccessLevel.unknown || recordKind == AccountRecordKind.unknown || sections != AccountAccessSections.All) return false
        return !write || canWrite
    }

    internal object Serializer : HandWrittenCodable<AccountAccessEntry>("AccountAccessEntry") {
        override fun init(c: KeyedDecodingContainer): AccountAccessEntry {
            val legacyAccess = tryOrNull { c.decode<String>("access") }
            val canonical = if (c.contains("level")) {
                tryOrNull { c.decode<AccountAccessLevel>("level") } ?: AccountAccessLevel.unknown
            } else {
                when (legacyAccess) {
                    "read" -> AccountAccessLevel.read
                    "write" -> AccountAccessLevel.write
                    else -> AccountAccessLevel.unknown
                }
            }
            val decodedKind = tryOrNull { c.decode<AccountRecordKind>("recordKind") } ?: AccountRecordKind.unknown
            val decodedSections = decodeSections(c)
            val declaredCanWrite = tryOrNull { c.decode<Boolean>("canWrite") } ?: false
            val isConsistent = isConsistent(canonical, legacyAccess, decodedSections, declaredCanWrite)
            return AccountAccessEntry(
                accountId = c.decode<String>("accountId"),
                username = c.decode<String>("username"),
                displayName = tryOrNull { c.decode<String>("displayName") },
                fullName = tryOrNull { c.decode<String>("fullName") },
                level = if (isConsistent) canonical else AccountAccessLevel.unknown,
                recordKind = decodedKind,
                sections = if (isConsistent && decodedKind != AccountRecordKind.unknown) decodedSections else AccountAccessSections.Unavailable,
                canWrite = isConsistent && declaredCanWrite && canonical != AccountAccessLevel.read && decodedKind != AccountRecordKind.unknown,
            )
        }

        override fun encode(value: AccountAccessEntry, c: KeyedEncodingContainer) {
            c.encode(value.accountId, "accountId")
            c.encode(value.username, "username")
            c.encodeIfPresent(value.displayName, "displayName")
            c.encodeIfPresent(value.fullName, "fullName")
            c.encode(value.level, "level")
            c.encode(value.recordKind, "recordKind")
            c.encode(value.canWrite, "canWrite")
            when (val sections = value.sections) {
                is AccountAccessSections.All -> c.encodeNil("sections")
                is AccountAccessSections.None -> c.encode(emptyList<String>(), "sections")
                is AccountAccessSections.Subset -> c.encode(sections.sections.map { it.rawValue }, "sections")
                is AccountAccessSections.Unavailable -> Unit
            }
        }

        private fun decodeSections(c: KeyedDecodingContainer): AccountAccessSections {
            if (!c.contains("sections")) return AccountAccessSections.Unavailable
            if (c.decodeNil("sections")) return AccountAccessSections.All
            val raw = tryOrNull { c.decode<List<String>>("sections") } ?: return AccountAccessSections.Unavailable
            if (raw.isEmpty()) return AccountAccessSections.None
            // A word that comes twice is a broken grant and stays refused.
            if (raw.toSet().size != raw.size) return AccountAccessSections.Unavailable
            // An unknown word is left out, the known ones stay usable.
            val sections = raw.mapNotNull { word ->
                AccountAccessSection.entries.fromRawValue(word).also {
                    if (it == null) {
                        UnknownServerEnumLog.noteFirstSighting(
                            of = word, vocabulary = "AccountAccessSection", consequence = "section ignored, known sections kept",
                        )
                    }
                }
            }
            return if (sections.isEmpty()) AccountAccessSections.None else AccountAccessSections.Subset(sections)
        }

        private fun isConsistent(level: AccountAccessLevel, legacyAccess: String?, sections: AccountAccessSections, canWrite: Boolean): Boolean {
            if (sections == AccountAccessSections.Unavailable) return false
            return when (level) {
                AccountAccessLevel.read -> (legacyAccess == null || legacyAccess == "read") && !canWrite
                AccountAccessLevel.write -> (legacyAccess == null || legacyAccess == "write") && canWrite
                // The role of the account; the sections limit what it sees on their own.
                AccountAccessLevel.manage -> (legacyAccess == null || legacyAccess == "write") && canWrite
                AccountAccessLevel.unknown -> false
            }
        }
    }
}

@Serializable(with = AccountAccess.Serializer::class)
data class AccountAccess(
    val accounts: List<AccountAccessEntry>,
    val active: AccountAccessEntry?,
    val recordKind: AccountRecordKind,
    val canSwitch: Boolean,
) {
    companion object {
        val ownerOnly = AccountAccess(accounts = emptyList(), active = null, recordKind = AccountRecordKind.self, canSwitch = false)
    }

    internal object Serializer : HandWrittenCodable<AccountAccess>("AccountAccess") {
        override fun init(c: KeyedDecodingContainer): AccountAccess {
            val accounts = c.decode<List<AccountAccessEntry>>("accounts")
            val active = c.decodeIfPresent<AccountAccessEntry>("active")
            val recordKind = tryOrNull { c.decode<AccountRecordKind>("recordKind") } ?: active?.recordKind ?: AccountRecordKind.self
            val canSwitch = tryOrNull { c.decode<Boolean>("canSwitch") } ?: accounts.isNotEmpty()
            val agrees = accounts.map { it.accountId }.toSet().size == accounts.size &&
                canSwitch == accounts.isNotEmpty() &&
                (if (active == null) recordKind == AccountRecordKind.self else recordKind == active.recordKind) &&
                (active == null || active in accounts)
            if (!agrees) throw SerializationException("Account access views disagree")
            return AccountAccess(accounts, active, recordKind, canSwitch)
        }

        override fun encode(value: AccountAccess, c: KeyedEncodingContainer) {
            c.encode(value.accounts, "accounts")
            c.encodeIfPresent(value.active, "active")
            c.encode(value.recordKind, "recordKind")
            c.encode(value.canSwitch, "canSwitch")
        }
    }
}

@Serializable
data class RecordSession(val epoch: Int, val scope: String? = null)

@Serializable(with = User.Serializer::class)
data class User(
    val id: String,
    val email: String? = null,
    val username: String? = null,
    val displayName: String? = null,
    /** The sign-in answers with id and name only; the rest comes with the profile. */
    val createdAt: Instant? = null,
    val accountAccess: AccountAccess = AccountAccess.ownerOnly,
    val accountAccessStatus: AccountAccessStatus = AccountAccessStatus.absent,
    val recordSession: RecordSession? = null,
) {
    internal object Serializer : HandWrittenCodable<User>("User") {
        override fun init(c: KeyedDecodingContainer): User {
            val access = if (c.contains("accountAccess")) tryOrNull { c.decode<AccountAccess>("accountAccess") } else null
            return User(
                id = c.decode<String>("id"),
                email = tryOrNull { c.decode<String>("email") },
                username = tryOrNull { c.decode<String>("username") },
                displayName = tryOrNull { c.decode<String>("displayName") },
                createdAt = tryOrNull { c.decodeDate("createdAt") },
                accountAccess = access ?: AccountAccess.ownerOnly,
                accountAccessStatus = when {
                    !c.contains("accountAccess") -> AccountAccessStatus.absent
                    access != null -> AccountAccessStatus.valid
                    else -> AccountAccessStatus.invalid
                },
                recordSession = tryOrNull { c.decode<RecordSession>("recordSession") },
            )
        }

        override fun encode(value: User, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encodeIfPresent(value.email, "email")
            c.encodeIfPresent(value.username, "username")
            c.encodeIfPresent(value.displayName, "displayName")
            value.createdAt?.let { c.encodeDate(it, "createdAt") }
            if (value.accountAccessStatus != AccountAccessStatus.absent) c.encode(value.accountAccess, "accountAccess")
            c.encodeIfPresent(value.recordSession, "recordSession")
        }
    }
}

@Serializable
data class UserProfile(
    val username: String? = null,
    val displayName: String? = null,
    val email: String? = null,
    val avatarUrl: String? = null,
    val dateOfBirth: WireDate? = null,
    val gender: String? = null,
    /** Not a whole number: the web stores 177.8 from feet and inches. */
    val heightCm: Double? = null,
    val locale: String? = null,
    val timezone: String? = null,
    val moodReminderEnabled: Boolean? = null,
    val fullName: String? = null,
    val insurerName: String? = null,
    /** Sensitive: never logged, never stored on the device. */
    val insuranceNumber: String? = null,
    val insurerIkNumber: String? = null,
    val timeFormat: String? = null,
    /** The date format in the four values older apps know. */
    val dateFormat: String? = null,
    /** The date format as chosen, since server 1.51. */
    val dateFormatExact: String? = null,
    val insuranceNumberCountry: String? = null,
    val insuranceGroupNumber: String? = null,
    /** The number in the form of its country, worded by the server. */
    val insuranceNumberDisplay: String? = null,
) {
    val insuranceNumberForDisplay: String?
        get() {
            val stored = insuranceNumber?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return null
            return insuranceNumberDisplay?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: stored
        }

    fun replacingInsurance(from: UserProfile): UserProfile = copy(
        insuranceNumber = from.insuranceNumber,
        insuranceNumberCountry = from.insuranceNumberCountry,
        insuranceGroupNumber = from.insuranceGroupNumber,
        insuranceNumberDisplay = from.insuranceNumberDisplay,
    )

    /** Whole centimetres, as the forms show and send them. */
    val heightCmRounded: Int?
        get() = heightCm?.let { safeServerInt(it) }?.toInt()

    fun replacingTimeFormat(value: String): UserProfile = copy(timeFormat = value)
    fun replacingLocale(value: String): UserProfile = copy(locale = value)
    fun replacingDateFormat(value: String): UserProfile = copy(dateFormat = value, dateFormatExact = value)

    /** The choice to show: a value this app does not know yet reads as the nearest one the server names beside it. */
    val shownDateFormat: String?
        get() = dateFormatExact?.takeIf { it in dateFormats } ?: dateFormat

    companion object {
        /** The values of `HLDateFormat`, which this module does not see. */
        val dateFormats = setOf("AUTO", "DMY", "DMY_SLASH", "MDY", "YMD")
    }
}

@Serializable
data class AuthSession(
    val token: String,
    val refreshToken: String? = null,
    /** The end of a window of 60 days that moves with every rotation. */
    val refreshTokenExpiresAt: WireDate? = null,
    /** When the sign-in ends for good. No rotation moves it. Null before server 1.51. */
    val sessionEndsAt: WireDate? = null,
    val user: User,
    val expiresAt: WireDate? = null,
)
