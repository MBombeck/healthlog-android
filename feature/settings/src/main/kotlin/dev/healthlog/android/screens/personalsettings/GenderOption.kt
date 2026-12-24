package dev.healthlog.android.screens.personalsettings

import dev.healthlog.android.util.RawRepresentable

/** The sex of the profile, as the form offers it. [label] is a key of the catalogue. */
enum class GenderOption(override val rawValue: String, val serverValue: String?, val label: String) : RawRepresentable {
    male("male", "MALE", "Male"),
    female("female", "FEMALE", "Female"),
    other("other", "OTHER", "Other"),
    unspecified("unspecified", null, "Prefer not to say"),
    ;

    companion object {
        operator fun invoke(serverValue: String?): GenderOption = entries.firstOrNull { it.serverValue != null && it.serverValue.equals(serverValue, ignoreCase = true) } ?: unspecified
    }
}

// inlined: id: rawValue
