package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized

// The server stores kg, mmHg and mg/dL. Values are converted when they are
// shown and nowhere else.

enum class WeightUnit(override val rawValue: String) : RawRepresentable {
    kg("kg"),
    lb("lb"),
    ;

    val id: String
        get() = rawValue

    val label: String
        get() = when (this) {
            kg -> localized("Kilograms (kg)")
            lb -> localized("Pounds (lb)")
        }

    val unitSuffix: String
        get() = when (this) {
            kg -> "kg"
            lb -> "lb"
        }
}

/** The account's system of units. Weight follows it unless this device has a choice of its own. */
enum class HLUnitPreference(override val rawValue: String) : RawRepresentable {
    metric("metric"),
    imperial("imperial"),
    ;

    val defaultWeightUnit: WeightUnit
        get() = when (this) {
            metric -> WeightUnit.kg
            imperial -> WeightUnit.lb
        }

    val label: String
        get() = when (this) {
            metric -> localized("settings.unitSystem.metric")
            imperial -> localized("settings.unitSystem.imperial")
        }

    companion object {
        const val defaultsKey = "hl.settings.unitPreference"

        /** What the server said last. Metric until it has said anything. */
        fun current(defaults: UserDefaults): HLUnitPreference = entries.fromRawValue(defaults.string(forKey = defaultsKey)) ?: metric
    }
}

enum class BloodPressureUnit(override val rawValue: String) : RawRepresentable {
    mmHg("mmHg"),
    kPa("kPa"),
    ;

    val id: String
        get() = rawValue

    val label: String
        get() = when (this) {
            mmHg -> localized("Millimeters of mercury (mmHg)")
            kPa -> localized("Kilopascals (kPa)")
        }

    val unitSuffix: String
        get() = when (this) {
            mmHg -> "mmHg"
            kPa -> "kPa"
        }
}

/** The account's unit, not the device's: the server converts a series into it. */
enum class GlucoseUnit(override val rawValue: String) : RawRepresentable {
    mgdL("mgdL"),
    mmolL("mmolL"),
    ;

    val id: String
        get() = rawValue

    val label: String
        get() = when (this) {
            mgdL -> localized("Milligrams per deciliter (mg/dL)")
            mmolL -> localized("Millimoles per liter (mmol/L)")
        }

    val unitSuffix: String
        get() = when (this) {
            mgdL -> "mg/dL"
            mmolL -> "mmol/L"
        }

    val serverValue: String
        get() = unitSuffix

    /** A value typed in this unit, in mg/dL. */
    fun canonicalMgdL(fromDisplayed: Double): Double = when (this) {
        mgdL -> fromDisplayed
        mmolL -> fromDisplayed / UnitPreferences.mgdLToMmolL
    }

    companion object {
        /** By the server's own rule: anything that is not "mmol/L" is mg/dL. */
        fun resolvedServerValue(raw: String?): GlucoseUnit = if (raw == mmolL.serverValue) mmolL else mgdL

        /** Swift: `init?(serverToken:)`. Null for a label that is no glucose unit. */
        fun of(serverToken: String?): GlucoseUnit? = entries.firstOrNull { it.serverValue == serverToken }
    }
}

/** The chosen units. [standard] converts nothing. */
data class UnitPreferences(
    val weight: WeightUnit = WeightUnit.kg,
    val bloodPressure: BloodPressureUnit = BloodPressureUnit.mmHg,
    val glucose: GlucoseUnit = GlucoseUnit.mgdL,
    /** Temperature, circumference, distance and speed follow this one. */
    val system: HLUnitPreference = HLUnitPreference.metric,
) {
    fun convertWeight(kgValue: Double): Double = when (weight) {
        WeightUnit.kg -> kgValue
        WeightUnit.lb -> kgValue * kgToLb
    }

    fun convertBloodPressure(mmHgValue: Double): Double = when (bloodPressure) {
        BloodPressureUnit.mmHg -> mmHgValue
        BloodPressureUnit.kPa -> mmHgValue * mmHgToKPa
    }

    fun convertGlucose(mgdLValue: Double): Double = when (glucose) {
        GlucoseUnit.mgdL -> mgdLValue
        GlucoseUnit.mmolL -> mgdLValue * mgdLToMmolL
    }

    companion object {
        val standard = UnitPreferences()

        internal const val kgToLb = 2.2046226218
        internal const val mmHgToKPa = 0.133322387415
        internal const val mgdLToMmolL = 1.0 / 18.0182
    }
}
