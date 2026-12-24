package dev.healthlog.android.stores

import dev.healthlog.android.models.Glp1DoseChangeDTO
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.pharmacokinetics.Glp1PK
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Three weeks back and nothing ahead, every six hours. */
val MedicationDetailStore.Companion.drugLevelChartOptions: Glp1PK.Options
    get() = Glp1PK.Options(windowHoursBefore = 21.0 * 24, windowHoursAfter = 0.0, stepHours = 6.0)

// MARK: - PK chart input

/** Each taken dose with the strength of its day, else with the one the medication has now. */
internal fun MedicationDetailStore.settledDoseEvents(): List<Glp1PK.DoseEvent> {
    val history = details?.doseChanges.orEmpty().sortedBy { it.effectiveFrom }
    val headlineDoseMg = MedicationDetailStore.parseHeadlineDose(medication.dose)
    return intakes.mapNotNull { event ->
        val takenAt = event.takenAt?.takeIf { !event.skipped } ?: return@mapNotNull null
        val mg = doseAt(takenAt, history = history) ?: headlineDoseMg
        if (mg == null || mg <= 0) null else Glp1PK.DoseEvent(takenAt = takenAt, doseMg = mg)
    }
}

// MARK: - The memoized compute

/** Once for each history that is complete. One that was worked out for an older load is thrown away. */
internal suspend fun MedicationDetailStore.recomputeDrugLevelSection() {
    val generation = pkGeneration
    val drugID = drug?.id
    val doses = if (hasSettledIntakeCollection && drugID != null) settledDoseEvents() else emptyList()
    if (drugID == null || doses.isEmpty()) {
        drugLevelSection = MedicationDetailStore.DrugLevelSection.Empty
        return
    }
    val asOf = HLClock.now()
    val curve = withContext(Dispatchers.Default) { MedicationDetailStore.makeDrugLevelCurve(drug = drugID, doses = doses, asOf = asOf) }
    if (generation == pkGeneration) drugLevelSection = MedicationDetailStore.DrugLevelSection.Curve(curve)
}

internal fun MedicationDetailStore.Companion.makeDrugLevelCurve(
    drug: GLP1DrugCatalog.DrugID,
    doses: List<Glp1PK.DoseEvent>,
    asOf: Instant,
): MedicationDetailStore.DrugLevelCurve {
    val samples = Glp1PK.curve(drug = drug, doses = doses, asOf = asOf, options = drugLevelChartOptions)
    val phases = samples.map { Glp1PK.shotPhase(drug = drug, doses = doses, asOf = asOf.addingTimeInterval(it.tHours * 3600)) }
    return MedicationDetailStore.DrugLevelCurve(doses = doses, samples = samples, phases = phases, asOf = asOf)
}

/** On every way out of `load`, or the page waits for ever. */
internal fun MedicationDetailStore.settleDrugLevelSectionIfStillLoading() {
    if (drugLevelSection is MedicationDetailStore.DrugLevelSection.Loading) drugLevelSection = MedicationDetailStore.DrugLevelSection.Empty
}

/** The last change before [takenAt]. One in another unit is passed over for the one before it. */
private fun doseAt(takenAt: Instant, history: List<Glp1DoseChangeDTO>): Double? =
    history.lastOrNull { it.effectiveFrom <= takenAt && it.doseUnit.equals("mg", ignoreCase = true) }?.doseValue

/** "7,5 mg" is 7.5: the first number in the text, read as the language writes it. */
internal fun MedicationDetailStore.Companion.parseHeadlineDose(dose: String, locale: Locale = Locale.getDefault()): Double? {
    fun Char.isPartOfNumber() = isDigit() || this == '.' || this == ','
    val token = dose.dropWhile { !it.isPartOfNumber() }.takeWhile { it.isPartOfNumber() }
    return if (token.isEmpty()) null else LocaleDecimalParser.parse(token, locale = locale)
}
// omitted: onDrugLevelCurveComputed: a test looks at the section
