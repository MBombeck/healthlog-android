package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/** The groups of the metrics, the same as on the web. The lists of the readings and the strip of the insights sort by them. */
enum class InsightsMetricCategory(override val rawValue: String) : RawRepresentable {
    vitals("vitals"),
    body("body"),
    activity("activity"),
    heart("heart"),
    hearing("hearing"),
    environment("environment"),
    metabolic("metabolic"),

    /** What a wearable reports under its own names. Only in the pager; the lists of the readings do not name it. */
    recovery("recovery"),
    ;

    val label: String
        get() = localized(
            when (this) {
                recovery -> "insights.deviceScores.title"
                vitals -> "Vitals"
                body -> "Body"
                activity -> "Activity"
                heart -> "Heart"
                hearing -> "Hearing"
                environment -> "Environment"
                metabolic -> "Metabolic"
            },
        )

    val tabStripPillIdentifier: String
        get() = "insights.tabStrip.pill.group.$rawValue"
}

/** Which page belongs to which group: a copy of the web's table. */
object InsightsCategoryGroups {
    /** The pages most people open. They stand by themselves, whatever the table says. */
    val pinnedSlugs: Set<String> = setOf(
        InsightsLayoutTileId.bloodPressure, InsightsLayoutTileId.weight, InsightsLayoutTileId.sleep, InsightsLayoutTileId.medications,
        InsightsLayoutTileId.mood,
    )

    /** Everything that is missing here stands by itself; the web leaves the breathing disturbances out on purpose. */
    val slugToCategory: Map<String, InsightsMetricCategory> = buildMap {
        fun put(category: InsightsMetricCategory, vararg slugs: String) = slugs.forEach { put(it, category) }
        put(
            InsightsMetricCategory.vitals,
            InsightsLayoutTileId.oxygen, InsightsLayoutTileId.bodyTemperature, InsightsLayoutTileId.respiratoryRate, InsightsLayoutTileId.pain,
        )
        put(
            InsightsMetricCategory.body,
            InsightsLayoutTileId.bmi, InsightsLayoutTileId.bodyWater, InsightsLayoutTileId.boneMass, InsightsLayoutTileId.fatFreeMass,
            InsightsLayoutTileId.fatMass, InsightsLayoutTileId.muscleMass, InsightsLayoutTileId.visceralFat, InsightsLayoutTileId.leanBodyMass,
            InsightsLayoutTileId.waist, InsightsLayoutTileId.waistToHeight,
        )
        put(
            InsightsMetricCategory.activity,
            InsightsLayoutTileId.steps, InsightsLayoutTileId.activeEnergy, InsightsLayoutTileId.workouts, InsightsLayoutTileId.flightsClimbed,
            InsightsLayoutTileId.walkingDistance, InsightsLayoutTileId.walkingSteadiness, InsightsLayoutTileId.walkingHeartRate,
            InsightsLayoutTileId.walkingAsymmetry, InsightsLayoutTileId.doubleSupportTime, InsightsLayoutTileId.stepLength,
            InsightsLayoutTileId.walkingSpeed, InsightsLayoutTileId.cardioFitness, InsightsLayoutTileId.falls, InsightsLayoutTileId.sixMinuteWalk,
            InsightsLayoutTileId.stairAscentSpeed, InsightsLayoutTileId.stairDescentSpeed, InsightsLayoutTileId.gripStrength,
        )
        put(
            InsightsMetricCategory.heart,
            InsightsLayoutTileId.pulse, InsightsLayoutTileId.restingPulse, InsightsLayoutTileId.hrv, InsightsLayoutTileId.pulseWaveVelocity,
            InsightsLayoutTileId.vascularAge, InsightsLayoutTileId.cardioRecovery,
        )
        put(InsightsMetricCategory.hearing, InsightsLayoutTileId.environmentalAudio, InsightsLayoutTileId.headphoneAudio, InsightsLayoutTileId.audioEvents)
        put(InsightsMetricCategory.environment, InsightsLayoutTileId.daylight)
        put(InsightsMetricCategory.metabolic, InsightsLayoutTileId.bloodGlucose, InsightsLayoutTileId.skinTemperature, InsightsLayoutTileId.wristTemperature)
    }

    fun category(forSlug: String): InsightsMetricCategory? = if (forSlug in pinnedSlugs) null else slugToCategory[forSlug]

    /** Null for a metric that stands by itself. */
    fun category(`for`: MetricKind): InsightsMetricCategory? = InsightsTabSlug.slug(forKind = `for`)?.let { category(forSlug = it) }
}

// inlined: slugForKind: InsightsTabSlug.slug
// omitted: recoveryKinds, InsightsStripAnchor, InsightsStripEntry, InsightsPagerPage, InsightsPagerPageID, strip, pages, page, scrollIdentity, overview, flat, special, group, metric, selection, category: the strip and the pager of the insights, with that area; the readings need the groups alone
