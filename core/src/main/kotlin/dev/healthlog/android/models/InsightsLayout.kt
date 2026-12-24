package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

/** `/api/insights/layout`: which pages Insights offers in its strip, in what order, and which sections the overview has. */
@Serializable(with = InsightsLayout.Serializer::class)
data class InsightsLayout(
    val version: Int = currentVersion,
    /** Null on a server that does not know them. */
    val sections: List<InsightsLayoutSection>? = null,
    val tiles: List<InsightsLayoutTile>,
    /** Goes back as `baseUpdatedAt`. */
    val updatedAt: String? = null,
) {
    val visibleTiles: List<InsightsLayoutTile>
        get() = orderedTiles.filter { it.visible }

    val orderedTiles: List<InsightsLayoutTile>
        get() = tiles.sortedBy { it.order }

    /** Without the overview, which is always the first and cannot be hidden. */
    val stripCustomizableTiles: List<InsightsLayoutTile>
        get() = orderedTiles.filter { it.id != InsightsLayoutTileId.overview }

    /** The rows of [newOrder] first, the others keep their order behind them. */
    fun reordering(newOrder: List<String>): InsightsLayout {
        val remaining = orderedTiles.toMutableList()
        val output = mutableListOf<InsightsLayoutTile>()
        for ((index, id) in newOrder.withIndex()) {
            val i = remaining.indexOfFirst { it.id == id }
            if (i >= 0) output += remaining.removeAt(i).copy(order = index)
        }
        val baseOrder = output.size
        remaining.forEachIndexed { offset, row -> output += row.copy(order = baseOrder + offset) }
        return withTiles(output)
    }

    fun togglingVisibility(forId: String): InsightsLayout =
        withTiles(tiles.map { if (it.id == forId) it.copy(visible = !it.visible) else it })

    /** The server refuses the whole body for one id it does not know. */
    fun filteringForServer(): InsightsLayout {
        val filtered = tiles.filter { it.id in InsightsLayoutTileId.serverKnownIds }
        return if (filtered.size == tiles.size) this else withTiles(filtered)
    }

    /** What this app can show comes first; a page of a newer server stays in the list, behind it. */
    fun reconciled(knownIds: Set<String> = InsightsLayoutTileId.serverKnownIds): InsightsLayout {
        val (known, unknown) = orderedTiles.partition { it.id in knownIds }
        return withTiles((known + unknown).mapIndexed { offset, row -> row.copy(order = offset) })
    }

    /** A change starts without the token; the repository holds the one of the last answer. */
    private fun withTiles(tiles: List<InsightsLayoutTile>) = InsightsLayout(version = version, sections = sections, tiles = tiles)

    internal object Serializer : HandWrittenCodable<InsightsLayout>("InsightsLayout") {
        override fun init(c: KeyedDecodingContainer) = InsightsLayout(
            version = c.decodeIfPresent<Int>("version") ?: currentVersion,
            // No list at all is an older server; a broken section goes alone.
            sections = (c.values["sections"] as? JsonArray)?.let { c.decodeLossyArray<InsightsLayoutSection>("sections") },
            tiles = c.decode<List<InsightsLayoutTile>>("tiles"),
            updatedAt = c.decodeIfPresent<String>("updatedAt"),
        )

        override fun encode(value: InsightsLayout, c: KeyedEncodingContainer) {
            c.encode(value.version, "version")
            c.encodeIfPresent(value.sections, "sections")
            c.encode(value.tiles, "tiles")
        }
    }

    companion object {
        const val currentVersion = 1

        /** Until the first answer is here. */
        val default: InsightsLayout by lazy {
            val shown = setOf(
                InsightsLayoutTileId.overview, InsightsLayoutTileId.weight, InsightsLayoutTileId.bloodPressure, InsightsLayoutTileId.pulse,
                InsightsLayoutTileId.restingPulse, InsightsLayoutTileId.mood, InsightsLayoutTileId.activeEnergy, InsightsLayoutTileId.medications,
            )
            val hidden = setOf(
                InsightsLayoutTileId.sleep, InsightsLayoutTileId.bmi, InsightsLayoutTileId.oxygen, InsightsLayoutTileId.bodyTemperature,
                InsightsLayoutTileId.hrv, InsightsLayoutTileId.workouts,
            )
            // Shown although they come last: their tiles on the home page lead here.
            val linked = setOf(
                InsightsLayoutTileId.steps, InsightsLayoutTileId.pain, InsightsLayoutTileId.waist, InsightsLayoutTileId.waistToHeight,
                InsightsLayoutTileId.gripStrength,
            )
            InsightsLayout(
                tiles = (shown + hidden + linked).mapIndexed { order, id -> InsightsLayoutTile(id, visible = id !in hidden, order = order) },
            )
        }
    }
}

/** The id is a text and no enum, so a section of a newer server survives a save. */
@Serializable
data class InsightsLayoutSection(val id: String, val visible: Boolean, val order: Int)

@Serializable(with = InsightsLayoutTile.Serializer::class)
data class InsightsLayoutTile(val id: String, val visible: Boolean, val order: Int) {
    internal object Serializer : HandWrittenCodable<InsightsLayoutTile>("InsightsLayoutTile") {
        override fun init(c: KeyedDecodingContainer) = InsightsLayoutTile(
            id = InsightsLayoutTileId.normalize(c.decode<String>("id")),
            visible = c.decode<Boolean>("visible"),
            order = c.decode<Int>("order"),
        )

        override fun encode(value: InsightsLayoutTile, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.visible, "visible")
            c.encode(value.order, "order")
        }
    }
}

/** The pages of Insights by the names of the server, and what they stand for here. */
object InsightsLayoutTileId {
    const val overview = "overview"
    const val bloodPressure = "blood-pressure"
    const val pulse = "pulse"
    const val oxygen = "oxygen"
    const val bodyTemperature = "body-temperature"
    const val respiratoryRate = "respiratory-rate"
    const val weight = "weight"
    const val bmi = "bmi"
    const val bodyWater = "body-water"
    const val boneMass = "bone-mass"
    const val fatFreeMass = "fat-free-mass"
    const val fatMass = "fat-mass"
    const val muscleMass = "muscle-mass"
    const val visceralFat = "visceral-fat"
    const val leanBodyMass = "lean-body-mass"
    const val activeEnergy = "active-energy"
    const val steps = "steps"
    const val workouts = "workouts"
    const val flightsClimbed = "flights-climbed"
    const val walkingDistance = "walking-distance"
    const val walkingSteadiness = "walking-steadiness"
    const val walkingHeartRate = "walking-heart-rate"
    const val walkingAsymmetry = "walking-asymmetry"
    const val doubleSupportTime = "double-support-time"
    const val stepLength = "step-length"
    const val walkingSpeed = "walking-speed"
    const val sleep = "sleep"
    const val restingPulse = "resting-pulse"
    const val hrv = "hrv"
    const val pulseWaveVelocity = "pulse-wave-velocity"
    const val vascularAge = "vascular-age"
    const val environmentalAudio = "environmental-audio"
    const val headphoneAudio = "headphone-audio"
    const val audioEvents = "audio-events"
    const val daylight = "daylight"
    const val bloodGlucose = "blood-glucose"
    const val skinTemperature = "skin-temperature"
    const val mood = "mood"
    const val medications = "medications"

    /** A page of its own and no row of the layout, so it is missing in [serverKnownIds]. */
    const val recovery = "recovery"
    const val pain = "pain"
    const val waist = "waist"
    const val waistToHeight = "waist-to-height"
    const val gripStrength = "grip-strength"
    const val cardioFitness = "cardio-fitness"
    const val falls = "falls"
    const val sixMinuteWalk = "six-minute-walk"
    const val stairAscentSpeed = "stair-ascent-speed"
    const val stairDescentSpeed = "stair-descent-speed"
    const val breathingDisturbances = "breathing-disturbances"
    const val cardioRecovery = "cardio-recovery"
    const val wristTemperature = "wrist-temperature"
    const val nutrients = "nutrients"
    const val bodyFat = "body-fat"
    const val ketones = "ketones"

    /** From `InsightsLayoutSections.swift`: the page of the recordings, no row of the layout either. */
    const val ecg = "ecg"

    /** What a save may name. One other id and the server refuses it all. */
    val serverKnownIds: Set<String> = setOf(
        overview, bloodPressure, pulse, oxygen, bodyTemperature, respiratoryRate, weight, bmi, bodyWater, boneMass, fatFreeMass, fatMass,
        muscleMass, visceralFat, leanBodyMass, activeEnergy, workouts, flightsClimbed, walkingDistance, walkingSteadiness, walkingHeartRate,
        walkingAsymmetry, doubleSupportTime, stepLength, walkingSpeed, sleep, restingPulse, hrv, pulseWaveVelocity, vascularAge,
        environmentalAudio, headphoneAudio, audioEvents, daylight, bloodGlucose, skinTemperature, mood, medications, cardioFitness, falls,
        sixMinuteWalk, stairAscentSpeed, stairDescentSpeed, breathingDisturbances, cardioRecovery, wristTemperature, steps, pain, waist,
        waistToHeight, gripStrength, nutrients, bodyFat, ketones,
    )

    /** The German names of servers up to 1.7. */
    val legacyAliases: Map<String, String> = mapOf(
        "blutdruck" to bloodPressure,
        "puls" to pulse,
        "sauerstoff" to oxygen,
        "koerpertemperatur" to bodyTemperature,
        "gewicht" to weight,
        "aktive-energie" to activeEnergy,
        "schlaf" to sleep,
        "ruhepuls" to restingPulse,
        "stimmung" to mood,
        "medikamente" to medications,
    )

    fun normalize(id: String): String = legacyAliases[id] ?: id

    private val catalogueTypeToServerId: Map<String, String> = mapOf(
        "WEIGHT" to weight,
        "PULSE" to pulse,
        "RESTING_HR" to restingPulse,
        "MOOD_SCORE" to mood,
        "MOOD_STABILITY" to mood,
        "ACTIVITY_STEPS" to activeEnergy,
        "MEDICATION_COMPLIANCE" to medications,
        "SLEEP_DURATION" to sleep,
        "BMI" to bmi,
        "BLOOD_PRESSURE" to bloodPressure,
        "OXYGEN_SATURATION" to oxygen,
        "BODY_TEMPERATURE" to bodyTemperature,
        "HRV" to hrv,
    )

    /** Null for a target that has no page. */
    fun serverId(forCatalogueType: String): String? = catalogueTypeToServerId[forCatalogueType]

    val kindToSlug: Map<MetricKind, String> = mapOf(
        MetricKind.bloodPressure to bloodPressure,
        MetricKind.pulse to pulse,
        MetricKind.spo2 to oxygen,
        MetricKind.bodyTemperature to bodyTemperature,
        MetricKind.respiratoryRate to respiratoryRate,
        MetricKind.weight to weight,
        MetricKind.bmi to bmi,
        MetricKind.bodyWater to bodyWater,
        MetricKind.boneMass to boneMass,
        MetricKind.fatFreeMass to fatFreeMass,
        MetricKind.fatMass to fatMass,
        MetricKind.muscleMass to muscleMass,
        MetricKind.visceralFat to visceralFat,
        MetricKind.leanBodyMass to leanBodyMass,
        MetricKind.activeEnergy to activeEnergy,
        MetricKind.steps to steps,
        MetricKind.flightsClimbed to flightsClimbed,
        MetricKind.distanceWalkingRunning to walkingDistance,
        MetricKind.walkingHeartRate to walkingHeartRate,
        MetricKind.walkingAsymmetry to walkingAsymmetry,
        MetricKind.walkingDoubleSupport to doubleSupportTime,
        MetricKind.walkingSteadiness to walkingSteadiness,
        MetricKind.walkingStepLength to stepLength,
        MetricKind.walkingSpeed to walkingSpeed,
        MetricKind.sleep to sleep,
        MetricKind.restingHeartRate to restingPulse,
        MetricKind.hrv to hrv,
        MetricKind.pulseWaveVelocity to pulseWaveVelocity,
        MetricKind.vascularAge to vascularAge,
        MetricKind.audioExposureEnvironment to environmentalAudio,
        MetricKind.audioExposureHeadphone to headphoneAudio,
        MetricKind.audioExposureEvent to audioEvents,
        MetricKind.timeInDaylight to daylight,
        MetricKind.glucose to bloodGlucose,
        MetricKind.skinTemperature to skinTemperature,
        MetricKind.vo2Max to cardioFitness,
        MetricKind.falls to falls,
        MetricKind.sixMinuteWalk to sixMinuteWalk,
        MetricKind.stairAscentSpeed to stairAscentSpeed,
        MetricKind.stairDescentSpeed to stairDescentSpeed,
        MetricKind.breathingDisturbances to breathingDisturbances,
        MetricKind.cardioRecovery to cardioRecovery,
        MetricKind.wristTemperature to wristTemperature,
        MetricKind.painNRS to pain,
        MetricKind.waistCircumference to waist,
        MetricKind.waistToHeight to waistToHeight,
        MetricKind.gripStrength to gripStrength,
    )

    val slugToKind: Map<String, MetricKind> = kindToSlug.entries.associate { (kind, slug) -> slug to kind }

    fun slug(forKind: MetricKind): String? = kindToSlug[forKind]

    fun kind(forSlug: String): MetricKind? = slugToKind[normalize(forSlug)]
}
