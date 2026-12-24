package dev.healthlog.android.models

import dev.healthlog.android.util.WireDate
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * What a medication does, as the server sees it: the targets it is held
 * against, their course, the start, the changes of the dose and the pauses, the
 * comparison before and after, and how regularly it was taken.
 *
 * Every figure is the server's. The app never works out a difference, a mean or
 * a rate, and what it shows is something that happened at the same time: never a
 * verdict, a score or advice about the dose. Fields that hold one word of a list
 * stay text, so a word of a newer server costs nothing.
 */
@Serializable
data class MedicationEfficacyDTO(
    val medicationId: String,
    val medicationName: String,
    val eligible: Boolean,
    /** Why there is nothing to show: `one_shot` or `no_target`. */
    val reason: String? = null,
    val startsOn: WireDate? = null,
    val resolution: Resolution,
    val windowDays: Int,
    val minWeeksPerSide: Int,
    val markers: Markers,
    val targets: List<Target>,
    val adherence: List<AdherencePoint>,
    val overrideOptions: OverrideOptions,
) {
    /** How the target was found: `override` (the person's choice), `atc`, `name` or `none`. */
    @Serializable
    data class Resolution(val tier: String, val cls: String? = null) {
        /** Only then "back to the default" is offered. */
        val isOverride: Boolean
            get() = tier == "override"
    }

    /** Marked on the chart of every target. */
    @Serializable
    data class Markers(
        /** What before and after are parted by. Null: no start can be told. */
        val start: WireDate? = null,
        /** `startsOn`, the day the person named, or `firstReading`. */
        val startSource: String? = null,
        val doseChanges: List<DoseChange>,
        val pauses: List<Pause>,
    ) {
        val startFromFirstReading: Boolean
            get() = startSource == "firstReading"

        @Serializable
        data class DoseChange(val at: WireDate, val label: String) {
            val id: Instant
                get() = at
        }

        /** Without [to] it goes on. */
        @Serializable
        data class Pause(val from: WireDate, val to: WireDate? = null) {
            val id: Instant
                get() = from
        }
    }

    /** One thing the medication is held against, a metric or a lab value. */
    @Serializable
    data class Target(
        /** `metric` or `lab`. */
        val kind: String,
        /** The type of the metric or the id of the marker. */
        val key: String,
        val label: String,
        val unit: String? = null,
        val primary: Boolean,
        /** The usual range of the population: a faint background, never a goal. */
        val referenceBand: ReferenceBand? = null,
        val series: List<Point>,
        val beforeAfter: BeforeAfter,
        val levelShift: LevelShift? = null,
        /** Only its caveat is read, see [showsAutocorrelationCaveat]. */
        @Serializable(with = SegmentedSerializer::class) val segmented: Segmented? = null,
        /** The sentence of the server, see [resultText]. */
        @Serializable(with = EffectResultSerializer::class) val result: EffectResult? = null,
    ) {
        val id: String
            get() = "$kind:$key"

        val isLab: Boolean
            get() = kind == "lab"

        @Serializable
        data class ReferenceBand(val low: Double, val high: Double)

        @Serializable
        data class Point(
            val t: WireDate,
            val value: Double,
            /** `in-range`, `below`, `above` or `unknown`: background, no verdict. The line has one colour. */
            val status: String? = null,
        ) {
            val id: Instant
                get() = t
        }

        /** Without [present] it says why in [reason], instead of a difference nobody can form. */
        @Serializable
        data class BeforeAfter(
            val present: Boolean,
            val reason: String? = null,
            val before: Side? = null,
            val after: Side? = null,
            val delta: Delta? = null,
        ) {
            @Serializable
            data class Side(val mean: Double, val count: Int, val from: WireDate, val to: WireDate)

            @Serializable
            data class Delta(val mean: Double, val pct: Double? = null)

            val isRenderable: Boolean
                get() = present && before != null && after != null && delta != null
        }

        /** A step the server found in the series. Named only near the start, and not put down to the medication. */
        @Serializable
        data class LevelShift(val present: Boolean, val at: WireDate? = null, val nearStart: Boolean? = null) {
            val isNearStart: Boolean
                get() = present && nearStart == true
        }
    }

    /** One day of how regularly it was taken, 0 to 100, as the server graded it. */
    @Serializable
    data class AdherencePoint(val date: WireDate, val rate: Double, val taken: Int, val missed: Int) {
        val id: Instant
            get() = date
    }

    /** What the person can hold the medication against instead. */
    @Serializable
    data class OverrideOptions(val metrics: List<MetricOption>, val biomarkers: List<BiomarkerOption>) {
        val isEmpty: Boolean
            get() = metrics.isEmpty() && biomarkers.isEmpty()

        @Serializable
        data class MetricOption(
            /** The type of the measurement, `WEIGHT`. */
            val key: String,
            val label: String,
        ) {
            val id: String
                get() = key
        }

        @Serializable
        data class BiomarkerOption(val id: String, val label: String, val unit: String)
    }
}

/** The person's own choice of a target, the one thing of this page that is stored. */
sealed interface EfficacyTargetSelection {
    /** By the type of its measurement. */
    data class Metric(val type: String) : EfficacyTargetSelection

    /** By the id of its marker. */
    data class Lab(val id: String) : EfficacyTargetSelection

    /** Back to what the server finds. */
    data object Clear : EfficacyTargetSelection
}

/** Names exactly one of the two, or clears. */
@Serializable
data class EfficacyTargetBody(
    val clear: Boolean? = null,
    val measurementType: String? = null,
    val biomarkerId: String? = null,
    val primary: Boolean? = null,
) {
    companion object {
        fun of(selection: EfficacyTargetSelection, primary: Boolean? = null): EfficacyTargetBody = when (selection) {
            is EfficacyTargetSelection.Metric -> EfficacyTargetBody(measurementType = selection.type, primary = primary)
            is EfficacyTargetSelection.Lab -> EfficacyTargetBody(biomarkerId = selection.id, primary = primary)
            is EfficacyTargetSelection.Clear -> EfficacyTargetBody(clear = true)
        }
    }
}

@Serializable
data class EfficacyTargetResult(val ok: Boolean? = null, val cleared: Boolean? = null)
