package dev.healthlog.android.screens.personalsettings

import dev.healthlog.android.models.InsuranceNumberCountry
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** What a field of the profile refuses before it is sent. Null when it is fine. */
object EditProfileFormValidator {
    const val identityTextMaxLength = 120

    fun displayNameError(`for`: String): String? {
        // Nobody has to have one. iOS 1.7 asks for it, and without it never saves the rest of the page either.
        return if (`for`.trimmingWhitespacesAndNewlines().characterCount > 50) localized("50 characters max.") else null
    }

    fun heightError(`for`: String): String? {
        val trimmed = `for`.trim()
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toIntOrNull() ?: return localized("Please enter a whole number.")
        return if (parsed in 50..300) null else localized("Value between 50 and 300 cm.")
    }

    fun fullNameError(`for`: String): String? = identityTextError(`for`)

    fun insurerNameError(`for`: String): String? = identityTextError(`for`)

    private fun identityTextError(`for`: String): String? =
        if (`for`.trimmingWhitespacesAndNewlines().characterCount > identityTextMaxLength) localized("120 characters max.") else null

    fun insuranceNumberError(`for`: String): String? =
        if (`for`.trimmingWhitespacesAndNewlines().replace(" ", "").characterCount > 16) localized("Please check the insurance number.") else null

    /** Countries whose number the server checks leave room for its spaces, dots and dashes; the others take what a card prints. */
    fun insuranceNumberError(`for`: String, country: String): String? {
        val trimmed = `for`.trimmingWhitespacesAndNewlines()
        if (trimmed.isEmpty()) return null
        if (country !in InsuranceNumberCountry.checkedCountries) return memberIDError(trimmed)
        val compact = trimmed.filterNot { it.isWhitespace() || it == '.' || it == '-' }
        return if (compact.characterCount > 16) localized("Please check the insurance number.") else null
    }

    fun groupNumberError(`for`: String): String? = memberIDError(`for`.trimmingWhitespacesAndNewlines())

    private fun memberIDError(`for`: String): String? = if (`for`.characterCount > 30) localized("profile.rejected.reason.invalidMemberId") else null

    fun insurerIkNumberError(`for`: String): String? {
        val compact = `for`.trimmingWhitespacesAndNewlines().replace(" ", "")
        return if (compact.isEmpty() || (compact.length == 9 && compact.all { it.isDigit() })) null else localized("The insurer ID must be 9 digits.")
    }
}

// omitted: t_please_enter_a_display_name_8540: nobody has to have one, see displayNameError
