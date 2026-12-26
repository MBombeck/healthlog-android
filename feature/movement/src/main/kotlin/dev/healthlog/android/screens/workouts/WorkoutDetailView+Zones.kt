package dev.healthlog.android.screens.workouts

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.WorkoutHeartRateZones
import dev.healthlog.android.models.WorkoutListEntryDTO
import kotlin.time.Duration.Companion.seconds

/**
 * The time in each zone. The zones a health store kept for the workout come
 * first, and the line under them says who set their limits; every other workout
 * shows those of the server.
 */
@Composable
internal fun HRZoneSection(workout: WorkoutListEntryDTO) {
    val zones = WorkoutDetailView.resolvedZones(workout, apple = null).ifEmpty { return }
    HLCard(localizedString("Heart-rate zones"), footer = WorkoutDetailView.zonesOrigin(workout, apple = null)?.let { localizedString(it) }) { HRZoneBar(zones) }
}

/** The key of the line under the zones. [apple]: what a health store of this phone says; Health Connect keeps no zones. */
fun WorkoutDetailView.zonesOrigin(from: WorkoutListEntryDTO, apple: WorkoutHeartRateZones?): String? = when ((apple ?: from.heartRateZones)?.source) {
    WorkoutHeartRateZones.Source.system -> "workout.zones.origin.system"
    WorkoutHeartRateZones.Source.user -> "workout.zones.origin.user"
    WorkoutHeartRateZones.Source.app -> "workout.zones.origin.app"
    null -> null
}

fun WorkoutDetailView.resolvedZones(from: WorkoutListEntryDTO, apple: WorkoutHeartRateZones?): List<HRZone> {
    val kept = apple ?: from.heartRateZones ?: return resolvedZones(from)
    return kept.zones.filter { it.seconds > 0 }.map { HRZone(it.zone, zoneLabel(it.zone), it.seconds.toDouble(), ramp = HRZone.ramp(it.zone, of = kept.zones.size)) }
}

// omitted: WorkoutZonesLookup, workoutID, isAskingForZones, appleWorkoutID, loadAppleZones: an iPhone asks Apple Health for the zones of its own workouts; Health Connect keeps none, so nothing is asked and the server's answer stands at once
// inlined: hrZoneSection: HRZoneSection
