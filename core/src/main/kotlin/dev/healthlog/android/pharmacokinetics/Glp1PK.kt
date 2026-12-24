package dev.healthlog.android.pharmacokinetics

import dev.healthlog.android.util.RawRepresentable
import java.time.Instant
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * How the level of a GLP-1 medication rises and falls, from one compartment
 * with absorption and elimination of the first order. Only the shape means
 * anything: a chart of it has no numbers on its axis and no unit, and a phase
 * is said in words. A finer model would invite people to read concentrations
 * off it, and that is what a medical device does.
 */
object Glp1PK {
    data class DoseEvent(val takenAt: Instant, val doseMg: Double)

    data class Sample(
        /** Before zero lies the past. */
        val tHours: Double,
        /** Without a unit. */
        val concentration: Double,
    )

    enum class ShotPhase(override val rawValue: String) : RawRepresentable {
        rising("rising"),
        peak("peak"),
        fading("fading"),

        /** No dose reaches here. */
        none("none"),
    }

    data class Options(val windowHoursBefore: Double = 14.0 * 24, val windowHoursAfter: Double = 7.0 * 24, val stepHours: Double = 6.0) {
        companion object {
            val default = Options()
        }
    }

    // MARK: - Curve

    /** One sample for each step of the window. Every dose adds its own curve. */
    fun curve(drug: GLP1DrugCatalog.DrugID, doses: List<DoseEvent>, asOf: Instant, options: Options = Options.default): List<Sample> {
        val step = maxOf(options.stepHours, 0.25)
        val doseOffsets = doses.map { (it.takenAt.secondsSince1970 - asOf.secondsSince1970) / 3600.0 to it.doseMg }
        val samples = mutableListOf<Sample>()
        var t = -options.windowHoursBefore
        while (t <= options.windowHoursAfter + 1e-9) {
            var total = 0.0
            for ((offsetHours, doseMg) in doseOffsets) total += singleDoseConcentration(drug = drug, doseMg = doseMg, tHours = t - offsetHours)
            samples += Sample(tHours = t, concentration = total)
            t += step
        }
        return samples
    }

    // MARK: - Phase

    /** Three hours before and after tell where it is going. */
    fun shotPhase(drug: GLP1DrugCatalog.DrugID, doses: List<DoseEvent>, asOf: Instant): ShotPhase {
        if (doses.isEmpty()) return ShotPhase.none
        val probe = 3.0
        val samples = curve(drug, doses, asOf, Options(windowHoursBefore = probe, windowHoursAfter = probe, stepHours = probe))
        if (samples.size < 3) return ShotPhase.none
        val (before, here, after) = samples
        if (here.concentration <= 0) return ShotPhase.none
        val peakWindow = maxOf(before.concentration, after.concentration)
        val flatGradient = abs(after.concentration - before.concentration) < peakWindow * 0.02
        if (flatGradient && here.concentration >= peakWindow * 0.99) return ShotPhase.peak
        return if (after.concentration > before.concentration) ShotPhase.rising else ShotPhase.fading
    }

    // MARK: - Internal math

    /** `C(t) = (F * D * Ka / (V * (Ka - Ke))) * (exp(-Ke t) - exp(-Ka t))`, and its limit where the two rates meet. */
    internal fun singleDoseConcentration(drug: GLP1DrugCatalog.DrugID, doseMg: Double, tHours: Double): Double {
        if (tHours <= 0) return 0.0
        val record = GLP1DrugCatalog.drug(`for` = drug)
        val ka = resolveKa(record)
        val ke = resolveKe(record)
        val f = record.pharmacology.bioavailability
        // For everybody: the shape does not depend on it.
        val referenceWeightKg = 70.0
        val v = record.pharmacology.vdLitersPerKg * referenceWeightKg
        if (v <= 0) return 0.0
        if (abs(ka - ke) < 1e-9) return (f * doseMg * ka / v) * tHours * exp(-ka * tHours)
        val scale = (f * doseMg * ka) / (v * (ka - ke))
        return scale * (exp(-ke * tHours) - exp(-ka * tHours))
    }

    internal fun resolveKa(record: GLP1DrugCatalog.DrugRecord): Double =
        record.pharmacology.absorptionRateHourlyKa?.takeIf { it > 0 } ?: ((3 * ln2) / maxOf(record.pharmacology.tmaxHours, 1.0))

    internal fun resolveKe(record: GLP1DrugCatalog.DrugRecord): Double = ln2 / maxOf(record.pharmacology.halfLifeDays * 24.0, 1e-6)

    private val ln2 = ln(2.0)
}

private val Instant.secondsSince1970: Double
    get() = epochSecond + nano / 1e9
