package dev.healthlog.android.screens.medications

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.util.Locale

/** What the form offers of the server's `treatmentClass`. */
enum class MedicationTreatmentClassOption(override val rawValue: String) : RawRepresentable {
    generic("GENERIC"),
    glp1("GLP1"),
    ;

    val id: String
        get() = rawValue

    val wireValue: String
        get() = rawValue

    val displayName: String
        get() = when (this) {
            generic -> localized("med.treatmentClass.generic")
            glp1 -> "GLP-1" // the name of the class, the same in every language
        }

    companion object {
        /**
         * The class as it may stand beside a medication's name. The default says
         * nothing about the medication, and neither does a value this version
         * does not know: null, never the raw value.
         */
        fun visibleName(forWireValue: String?): String? = when (val option = forWireValue?.let { entries.fromRawValue(it.uppercase(Locale.ROOT)) }) {
            null, generic -> null
            glp1 -> option.displayName
        }
    }
}
