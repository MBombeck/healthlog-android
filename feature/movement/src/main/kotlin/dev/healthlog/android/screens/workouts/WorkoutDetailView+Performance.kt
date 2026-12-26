package dev.healthlog.android.screens.workouts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.models.WorkoutMetadataDTO
import dev.healthlog.android.models.WorkoutPerformanceDTO
import dev.healthlog.android.util.localized
import java.util.Locale

/** One figure of the watch: the key of its name, the finished value, and the end of its identifier. */
data class PerformanceRow(val title: String, val value: String, val id: String)

/** What the watch made of the session, a row for each figure the server sends. */
@Composable
internal fun PerformanceSection(workout: WorkoutListEntryDTO) {
    val rows = workout.performance?.let { WorkoutDetailView.performanceRows(it) }.orEmpty().ifEmpty { return }
    HLCard(localizedString("workout.performance.title"), Modifier.testTag("workout.performance"), layout = HLCardLayout.rows) {
        for (row in rows) HLRow(localizedString(row.title), Modifier.testTag("workout.performance.${row.id}"), value = row.value)
    }
}

/** In the order of the web. The bounce comes in millimetres and reads in centimetres; of the two feet the server sends the left one. */
fun WorkoutDetailView.performanceRows(performance: WorkoutPerformanceDTO, locale: Locale = Locale.getDefault()): List<PerformanceRow> = buildList {
    fun add(id: String, title: String, figure: Double?, text: (Double) -> String) {
        if (figure != null) add(PerformanceRow(title, text(figure), id))
    }
    fun number(digits: IntRange) = { value: Double -> HLValueFormat.number(value, fractionDigits = digits, locale = locale) }
    fun string(unit: HLUnit, digits: IntRange = 0..0) = { value: Double -> HLValueFormat.string(value, unit, fractionDigits = digits, locale = locale) }
    add("aerobic", "workout.performance.aerobicEffect", performance.aerobicTrainingEffect, number(1..1))
    add("anaerobic", "workout.performance.anaerobicEffect", performance.anaerobicTrainingEffect, number(1..1))
    add("load", "workout.performance.load", performance.trainingLoad, number(0..0))
    add("recovery", "workout.performance.recovery", performance.recoveryTimeMin) { HLTimeFormat.duration(it * 60, locale = locale) }
    add("sweat", "workout.performance.sweatLoss", performance.sweatLossMl, string(HLUnit.Milliliters))
    add("power", "workout.performance.power", performance.avgPowerW, string(HLUnit.Custom("W")))
    add("oscillation", "workout.performance.verticalOscillation", performance.avgVerticalOscillationMm?.div(10), string(HLUnit.Centimeters, 1..1))
    add("groundContact", "workout.performance.groundContact", performance.avgGroundContactTimeMs, string(HLUnit.Milliseconds))
    add("balance", "workout.performance.balance", performance.avgGroundContactBalancePct) { left ->
        val share = number(0..1)
        localized("workout.performance.balanceValue %@ %@", share(left), share(100 - left))
    }
}

/** The strain of the session, of a band too that recorded it beside another device. Older servers keep it in the metadata. */
fun WorkoutDetailView.strain(performance: WorkoutPerformanceDTO?, metadata: WorkoutMetadataDTO?): Double? =
    performance?.strain ?: metadata?.whoopWorkoutStrain?.takeIf { it > 0 }
