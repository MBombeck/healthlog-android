package dev.healthlog.android.models

import dev.healthlog.android.util.rounded

/** Pulse pressure and mean arterial pressure, computed from one reading and never stored. */
data class BPDerivedReadout(
    /** Whole mmHg. */
    val pulsePressure: Int,
    val meanArterialPressure: Int,
) {
    companion object {
        /** Null when a half is missing or the systolic one is not the higher. */
        fun derive(systolic: Double?, diastolic: Double?): BPDerivedReadout? {
            val sys = systolic ?: return null
            val dia = diastolic ?: return null
            if (!sys.isFinite() || !dia.isFinite() || sys <= dia) return null

            return BPDerivedReadout(
                pulsePressure = (sys - dia).rounded().toInt(),
                meanArterialPressure = ((sys + 2 * dia) / 3).rounded().toInt(),
            )
        }
    }
}
