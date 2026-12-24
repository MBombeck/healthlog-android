package dev.healthlog.android.models

import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** From `AvatarBadge.swift`: the first letter of the first and of the last word of the name, "?" without one. */
val UserProfile.avatarInitials: String
    get() = makeInitials(from = displayName, username = username)

/** The name of the profile, else the one the sign-in knew. */
fun UserProfile.Companion.initials(profile: UserProfile?, user: User?): String = makeInitials(
    from = profile?.displayName?.trimmedNonEmpty ?: user?.displayName?.trimmedNonEmpty,
    username = profile?.username?.trimmedNonEmpty ?: user?.username?.trimmedNonEmpty,
)

fun makeInitials(from: String?, username: String?): String {
    val parts = (from?.trimmedNonEmpty ?: username?.trimmedNonEmpty ?: return "?").split(Regex("\\s+"))
    val firstLetter = parts.first().prefixCharacters(1).uppercase()
    val lastLetter = if (parts.size >= 2) parts.last().prefixCharacters(1).uppercase() else ""
    return (firstLetter + lastLetter).ifEmpty { "?" }
}

private val String.trimmedNonEmpty: String?
    get() = trimmingWhitespacesAndNewlines().ifEmpty { null }
