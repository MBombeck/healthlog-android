package dev.healthlog.android.stores

import dev.healthlog.android.models.DashboardMetric
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.SeriesPoint
import dev.healthlog.android.models.scored
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.SeriesDownsampler
import java.time.Instant
import kotlin.math.abs

// Two tiles whose readings are on no page of readings: the mood is entries of
// its own, and the BMI is a card the server works out for the summary.

/** The headline is the last mood somebody logged, never a mean. The line is a mean for each day, calmed over three of them. */
internal fun DashboardStore.Companion.moodTileState(entries: List<MoodEntry>): MetricDataState {
    val scored = MoodEntry.scored(entries)
    // An entry whose level this app cannot name has no number for the tile and does not hide the one before it.
    val newest = scored.reduceOrNull { best, next -> if (next.entry.recordedAt >= best.entry.recordedAt) next else best }
        ?: return MetricDataState.Empty(EmptyReason.NoData)
    return MetricDataState.Ready(
        latest = Measurement(
            id = newest.entry.id,
            kind = MetricKind.mood,
            recordedAt = newest.entry.recordedAt,
            value = MeasurementValue.Scalar(newest.score.toDouble()),
            source = MeasurementSource.manual,
        ),
        samples = smoothed(dailyMeanMoodSamples(from = entries), window = moodSparklineSmoothingWindow),
    )
}

/** Days. Seven would press the few points of a tile into a flat line. */
internal val DashboardStore.Companion.moodSparklineSmoothingWindow: Int
    get() = 3

/** The mean of each day and its neighbours on both sides. Two points stay as they are: they would become one line. */
internal fun DashboardStore.Companion.smoothed(samples: List<Measurement>, window: Int): List<Measurement> {
    if (window <= 1 || samples.size <= 2) return samples
    val radius = window / 2
    val calendar = Calendar.current
    return samples.map { sample ->
        val sampleDay = calendar.day(sample.recordedAt).toEpochDay()
        val neighbours = samples.filter { abs(calendar.day(it.recordedAt).toEpochDay() - sampleDay) <= radius }
        Measurement(
            id = sample.id,
            kind = sample.kind,
            recordedAt = sample.recordedAt,
            value = MeasurementValue.Scalar(neighbours.map { it.value.primaryComponent }.fold(0.0, Double::plus) / neighbours.size),
            source = sample.source,
        )
    }
}

private fun dailyMeanMoodSamples(from: List<MoodEntry>): List<Measurement> {
    val points = MoodEntry.scored(from).map { SeriesPoint(id = it.entry.id, at = it.entry.recordedAt, value = it.score.toDouble(), secondary = null) }
    return SeriesDownsampler.aggregate(points, by = SeriesDownsampler.Bucket.day).map { point ->
        Measurement(id = point.id, kind = MetricKind.mood, recordedAt = point.at, value = MeasurementValue.Scalar(point.value), source = MeasurementSource.manual)
    }
}

/** The card of the server and nothing else: what a scale worked out with a height of its own is a reading, not the headline. No samples: the tile draws the line of the card. */
internal fun DashboardStore.Companion.bmiTileState(card: DashboardMetric?, now: Instant = HLClock.now()): MetricDataState {
    val value = card?.latestValue?.takeIf { it.isFinite() } ?: return MetricDataState.Empty(EmptyReason.NoData)
    val latest = Measurement(id = "summary-bmi", kind = MetricKind.bmi, recordedAt = card.updatedAt ?: now, value = MeasurementValue.Scalar(value))
    return MetricDataState.Ready(latest = latest, samples = emptyList())
}

/** A tile that is known stays on the summary it was read from. */
internal fun DashboardStore.syncBMITileStateWithSummary(now: Instant = HLClock.now()) {
    if (MetricKind.bmi !in metricStates) return
    val next = DashboardStore.bmiTileState(card = summary?.metrics?.firstOrNull { it.kind == MetricKind.bmi }, now = now)
    if (metricStates[MetricKind.bmi] != next) metricStates = metricStates + (MetricKind.bmi to next)
}

// omitted: fanOutKindScopedFallback, kindScopedTileFallbackKinds: gone since iOS 1.7.3, tileFallbackReadings reads the own page of a kind
