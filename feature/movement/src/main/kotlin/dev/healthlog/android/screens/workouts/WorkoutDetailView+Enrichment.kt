package dev.healthlog.android.screens.workouts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.WorkoutListEntryDTO
import dev.healthlog.android.util.rounded
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

/** The zones of the server, else those of the band from the metadata. Only zones with time in them, the lowest first. */
fun WorkoutDetailView.resolvedZones(from: WorkoutListEntryDTO): List<HRZone> = from.zones?.zones.orEmpty()
    .filter { it.seconds > 0 }
    .map { HRZone(index = it.zone, label = zoneLabel(it.zone), seconds = it.seconds) }
    .sortedBy { it.index }
    .ifEmpty { orderedZones(from.metadata?.zoneDurations) }

/** The band counts in milliseconds, under names of its own. */
fun WorkoutDetailView.orderedZones(from: Map<String, Double>?): List<HRZone> = from.orEmpty().mapNotNull { (key, millis) ->
    val index = zoneIndex(key)
    if (millis <= 0 || index == null) null else HRZone(index = index, label = zoneLabel(index), seconds = millis / 1000)
}.sortedBy { it.index }

/** "zone_three_milli" is 3. Without the word "zone" first: it has a "one" in it. */
fun WorkoutDetailView.zoneIndex(`for`: String): Int? {
    val remainder = `for`.lowercase(Locale.ROOT).replace("zone", "")
    val word = listOf("zero", "one", "two", "three", "four", "five").indexOfFirst { it in remainder }
    return if (word >= 0) word else remainder.lastOrNull { it.isDigit() }?.digitToInt()
}

fun WorkoutDetailView.zoneLabel(index: Int): String = "Z$index"

/** Every whole kilometre with its pace. Without a track there are none. */
@Composable
internal fun SplitsSection(workout: WorkoutListEntryDTO) {
    val splits = workout.splits.orEmpty().ifEmpty { return }
    HLCard(localizedString("workout.splits.title"), layout = HLCardLayout.rows) {
        for (split in splits) {
            HLRow(
                localizedString("workout.splits.km %lld", split.km),
                detail = WorkoutFormatter.paceLabel(secondsPerKm = split.paceSecPerKm.toDouble()),
                value = WorkoutFormatter.duration(split.durationSec),
            )
        }
    }
}

/** What is usual for this person in this sport, never for others. */
@Composable
internal fun SportContextSection(workout: WorkoutListEntryDTO) {
    val context = workout.sportContext?.takeIf { it.avgDurationSec > 0 } ?: return
    HLCard(localizedString("workout.sportContext.title %lld", context.count)) {
        HLFlowLayout(Modifier.fillMaxWidth(), spacing = HLLayout.statCellGap, lineSpacing = HLSpace.sm) {
            WorkoutFormatter.duration(context.avgDurationSec)?.let { SportContextStat("Duration", it) }
            context.avgDistanceM?.takeIf { it > 0 }?.let { SportContextStat("Distance", WorkoutFormatter.distanceLabel(it)) }
            context.avgAvgHr?.takeIf { it > 0 }?.let { SportContextStat("workout.stat.avgHeartRate", "${it.rounded().toInt()} bpm") }
        }
    }
}

@Composable
private fun SportContextStat(labelKey: String, value: String) = Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
    Text(localizedString(labelKey), font = Font.hlCaption, foregroundStyle = HLText.secondary)
    Text(value, HLTextRole.compactValue)
}
