package dev.healthlog.android.screens.medications

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized
import java.util.Locale

/** The treatment classes the server knows. */
enum class MedicationTreatmentClassOption(override val rawValue: String) : RawRepresentable {
    generic("GENERIC"),
    glp1("GLP1"),
    ;

    val id: String get() = rawValue
    val wireValue: String get() = rawValue

    val displayName: String
        get() = when (this) {
            generic -> localized("med.treatmentClass.generic")
            // The name of the class, the same in every language.
            glp1 -> "GLP-1"
        }

    companion object {
        /** The name where it tells something. "Generic" is the default and says nothing. */
        fun visibleName(forWireValue: String?): String? =
            when (val option = entries.fromRawValue(forWireValue?.uppercase(Locale.ROOT))) {
                null, generic -> null
                glp1 -> option.displayName
            }
    }
}
