package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.SleepSegment
import dev.healthlog.android.models.SleepSession
import dev.healthlog.android.models.SleepStage
import java.time.Instant

/** Eight hours in bed, with stretches in minutes from their start. */
internal object SleepNightFixture {
    val base: Instant = Instant.parse("2026-11-29T22:00:00Z")

    fun segment(stage: SleepStage, from: Long, to: Long) = SleepSegment(stage, base.plusSeconds(from * 60), base.plusSeconds(to * 60), minutes = (to - from).toInt())

    fun session(vararg segments: SleepSegment, stages: Map<SleepStage, Int> = emptyMap()) = SleepSession(
        night = Instant.parse("2026-11-30T00:00:00Z"), source = "TEST", start = base, end = base.plusSeconds(480 * 60), asleepMinutes = null, inBedMinutes = null,
        awakeMinutes = null, awakenings = null, stages = stages, segments = segments.toList(),
    )

    /** A night with a stretch before it, one past its end, one outside, and the time in bed. */
    val overlapping = session(
        segment(SleepStage.deep, 400, 600), segment(SleepStage.inBed, 0, 480), segment(SleepStage.core, -30, 90), segment(SleepStage.rem, 500, 520),
    )
}
