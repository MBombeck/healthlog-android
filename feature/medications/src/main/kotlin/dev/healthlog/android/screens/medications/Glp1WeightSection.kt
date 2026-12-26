package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Glp1Plateau
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayDelta
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.util.tryOrNull
import java.time.LocalDate
import java.time.ZoneOffset

object Glp1WeightSection {
    fun change(kilograms: Double, units: UnitPreferences): String =
        HLValueFormat.delta(units.displayDelta(kilograms, MetricKind.weight), HLUnit.Custom(units.unitLabel(MetricKind.weight)), fractionDigits = 1..1)

    fun dose(plateau: Glp1Plateau): String = "${HLValueFormat.number(plateau.doseValue, fractionDigits = 0..3)}\u00A0${plateau.doseUnit}"

    fun since(day: String): String? = tryOrNull { LocalDate.parse(day) }?.let { MedicationCourseFormat.day(it.atStartOfDay(ZoneOffset.UTC).toInstant()) }
}

/** What the weight did over the window the server compares, while the dose stayed the same. */
@Composable
fun Glp1WeightSection(medication: Medication, answer: Glp1Plateau.Answer?, medications: List<Medication>, units: UnitPreferences) {
    val plateau = answer?.plateau ?: return
    if (!plateau.belongs(to = medication, among = medications)) return
    HLSectionHeader(localizedString("med.glp1Weight.title"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("med.glp1Weight")) {
        HLFactGroup {
            HLFactRow(
                localizedString("med.glp1Weight.window %lld", answer.windowDays), Glp1WeightSection.change(plateau.weightDeltaKg, units),
                detail = localizedString("med.glp1Weight.readings %lld", plateau.readingsCount),
            )
            Glp1WeightSection.since(plateau.doseSince)?.let { HLFactRow(localizedString("med.glp1Weight.doseSince %@", Glp1WeightSection.dose(plateau)), it) }
        }
    }
}
