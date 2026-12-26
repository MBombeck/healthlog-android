package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** A result is a number, or a word ("negativ"). A form sends one of the two, never an empty number for a word. */
enum class LabResultType(override val rawValue: String) : RawRepresentable {
    numeric("numeric"),
    qualitative("qualitative"),
    ;

    val pickerLabel: String get() = localized(if (this == numeric) "labs.form.numeric" else "labs.form.qualitative")
}

/** The words the form offers. They fill the field and do not bind it: anything else can be typed. */
enum class LabQualitativeSuggestion(override val rawValue: String) : RawRepresentable {
    negative("negative"),
    positive("positive"),
    borderline("borderline"),
    ;

    /** What is shown is also what is sent: the words of the person, no code. */
    val text: String
        get() = when (this) {
            negative -> localized("labs.form.qualNegative")
            positive -> localized("labs.form.qualPositive")
            borderline -> localized("labs.form.qualBorderline")
        }
}
