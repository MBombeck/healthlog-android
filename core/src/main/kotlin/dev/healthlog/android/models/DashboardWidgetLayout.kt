package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.tryDecode
import kotlinx.serialization.Serializable

/** `GET` and `PUT /api/dashboard/widgets`: which tiles the home page has, in what order, and the choices beside them. */
@Serializable(with = DashboardWidgetLayout.Serializer::class)
data class DashboardWidgetLayout(
    val version: Int = currentVersion,
    val widgets: List<DashboardWidgetConfig>,
    /** Raw ids, so the ring of a newer server survives a save. Null: this server does not know the field, or the save leaves it out. */
    val selectedScoreRings: List<String>? = null,
    val heroRingOrder: List<String>? = null,
    /**
     * 2 once a save under 1.51 carried the order of the rings. Null does not
     * mean "never saved": an order saved under 1.50 has no mark either. The
     * server sets it, [wireBody] never sends it.
     */
    val heroRingsVersion: Int? = null,
    /** Null: the server filters nothing. Empty: every kind is off. */
    val enabledHeroItemKinds: List<String>? = null,
    /** Whether the top card of Today stands. */
    val todayCardVisible: Boolean? = null,
    /** Whether "All values" under the row of tiles is open. */
    val tilesExpanded: Boolean? = null,
    /** Goes back as `baseUpdatedAt`, so a write made from an old state is refused. */
    val updatedAt: String? = null,
) {
    /** The preferences beside the widgets, each sent only by the save that changes it. */
    enum class Preference { selectedScoreRings, heroRingOrder, enabledHeroItemKinds, todayCardVisible, tilesExpanded }

    /** Ordered by [DashboardWidgetConfig.order], hidden ones left out. */
    val visibleTiles: List<DashboardWidgetConfig>
        get() = widgets.filter { it.effectiveTileVisible }.sortedBy { it.order }

    /** The rows of [newOrder] first and numbered by their place there. The others keep their order behind them. */
    fun reordering(newOrder: List<String>): DashboardWidgetLayout {
        val remaining = widgets.sortedBy { it.order }.toMutableList()
        val output = mutableListOf<DashboardWidgetConfig>()
        for ((index, id) in newOrder.withIndex()) {
            val i = remaining.indexOfFirst { it.id == id }
            if (i >= 0) output += remaining.removeAt(i).copy(order = index)
        }
        val baseOrder = output.size
        remaining.forEachIndexed { offset, row -> output += row.copy(order = baseOrder + offset) }
        return changing(widgets = output)
    }

    /** Shows or hides one tile; a shown one can move behind all others. An unknown id changes nothing. */
    fun settingTileVisible(forId: String, visible: Boolean, moveToTailWhenShowing: Boolean): DashboardWidgetLayout {
        if (widgets.none { it.id == forId }) return this
        val tailOrder = (widgets.maxOfOrNull { it.order } ?: -1) + 1
        return changing(
            widgets = widgets.map { row ->
                if (row.id != forId) row
                else row.copy(tileVisible = visible, order = if (visible && moveToTailWhenShowing) tailOrder else row.order)
            },
        )
    }

    fun togglingTileVisibility(forId: String): DashboardWidgetLayout =
        changing(widgets = widgets.map { if (it.id == forId) it.copy(tileVisible = !it.effectiveTileVisible) else it })

    internal object Serializer : HandWrittenCodable<DashboardWidgetLayout>("DashboardWidgetLayout") {
        override fun init(c: KeyedDecodingContainer) = DashboardWidgetLayout(
            version = c.decode<Int>("version"),
            widgets = c.decode<List<DashboardWidgetConfig>>("widgets"),
            selectedScoreRings = c.decodeIfPresent<List<String>>("selectedScoreRings"),
            heroRingOrder = c.decodeIfPresent<List<String>>("heroRingOrder"),
            heroRingsVersion = c.tryDecode<Int>("heroRingsVersion"),
            enabledHeroItemKinds = c.decodeIfPresent<List<String>>("enabledHeroItemKinds"),
            todayCardVisible = c.tryDecode<Boolean>("todayCardVisible"),
            tilesExpanded = c.tryDecode<Boolean>("tilesExpanded"),
            updatedAt = c.decodeIfPresent<String>("updatedAt"),
        )

        /** A preference that is null stays out and the server keeps it; `updatedAt` is only read, it travels as `baseUpdatedAt`. */
        override fun encode(value: DashboardWidgetLayout, c: KeyedEncodingContainer) {
            c.encode(value.version, "version")
            c.encode(value.widgets, "widgets")
            c.encodeIfPresent(value.selectedScoreRings, "selectedScoreRings")
            c.encodeIfPresent(value.heroRingOrder, "heroRingOrder")
            c.encodeIfPresent(value.heroRingsVersion, "heroRingsVersion")
            c.encodeIfPresent(value.enabledHeroItemKinds, "enabledHeroItemKinds")
            c.encodeIfPresent(value.todayCardVisible, "todayCardVisible")
            c.encodeIfPresent(value.tilesExpanded, "tilesExpanded")
        }
    }

    companion object {
        /** `DASHBOARD_LAYOUT_VERSION` of the server. */
        const val currentVersion: Int = 1

        /** Until the first answer is here, and for an account without a layout: every tile, in the order of the server. */
        val default: DashboardWidgetLayout by lazy {
            fun row(id: String, visible: Boolean, tileVisible: Boolean, order: Int) = DashboardWidgetConfig(id, visible, tileVisible, order)
            DashboardWidgetLayout(
                widgets = listOf(
                    row(DashboardWidgetId.weight, visible = true, tileVisible = true, order = 0),
                    row(DashboardWidgetId.bp, visible = true, tileVisible = true, order = 1),
                    row(DashboardWidgetId.pulse, visible = true, tileVisible = true, order = 2),
                    row(DashboardWidgetId.bodyFat, visible = true, tileVisible = true, order = 3),
                    row(DashboardWidgetId.mood, visible = true, tileVisible = true, order = 4),
                    row(DashboardWidgetId.bpInTarget, visible = true, tileVisible = true, order = 5),
                    row(DashboardWidgetId.medications, visible = true, tileVisible = true, order = 6),
                    row(DashboardWidgetId.sleep, visible = false, tileVisible = true, order = 7),
                    row(DashboardWidgetId.steps, visible = false, tileVisible = true, order = 8),
                    row(DashboardWidgetId.glucose, visible = false, tileVisible = true, order = 9),
                    row(DashboardWidgetId.totalBodyWater, visible = false, tileVisible = true, order = 10),
                    row(DashboardWidgetId.boneMass, visible = false, tileVisible = true, order = 11),
                    row(DashboardWidgetId.oxygenSaturation, visible = false, tileVisible = true, order = 12),
                    row(DashboardWidgetId.achievements, visible = true, tileVisible = false, order = 13),
                    row(DashboardWidgetId.vo2Max, visible = false, tileVisible = true, order = 14),
                    row(DashboardWidgetId.restingHeartRate, visible = false, tileVisible = true, order = 15),
                    row(DashboardWidgetId.hrv, visible = false, tileVisible = true, order = 16),
                    row(DashboardWidgetId.bodyTemperature, visible = false, tileVisible = true, order = 17),
                    row(DashboardWidgetId.walkingSpeed, visible = false, tileVisible = true, order = 18),
                    row(DashboardWidgetId.walkingAsymmetry, visible = false, tileVisible = true, order = 19),
                    row(DashboardWidgetId.walkingStepLength, visible = false, tileVisible = true, order = 20),
                    row(DashboardWidgetId.bmi, visible = false, tileVisible = true, order = 21),
                    row(DashboardWidgetId.walkingDoubleSupport, visible = false, tileVisible = true, order = 22),
                    row(DashboardWidgetId.respiratoryRate, visible = false, tileVisible = true, order = 23),
                    row(DashboardWidgetId.audioExposureEnvironment, visible = false, tileVisible = true, order = 24),
                    row(DashboardWidgetId.audioExposureHeadphone, visible = false, tileVisible = true, order = 25),
                    row(DashboardWidgetId.painNRS, visible = false, tileVisible = true, order = 26),
                    row(DashboardWidgetId.gripStrength, visible = false, tileVisible = true, order = 27),
                    row(DashboardWidgetId.waistCircumference, visible = false, tileVisible = true, order = 28),
                    row(DashboardWidgetId.waistToHeight, visible = false, tileVisible = true, order = 29),
                ),
            )
        }
    }
}

/** One row of the layout. [id] is a widget of the server, not a kind; `DashboardWidgetId.metricKind` translates. */
@Serializable(with = DashboardWidgetConfig.Serializer::class)
data class DashboardWidgetConfig(
    val id: String,
    val visible: Boolean,
    val tileVisible: Boolean? = null,
    val order: Int,
    /** The tile always makes the row. Null is never sent and the server keeps what it has, false takes the pin away. */
    val pinned: Boolean? = null,
) {
    val isRowPinned: Boolean
        get() = pinned == true

    val effectiveTileVisible: Boolean
        get() = tileVisible ?: visible

    internal object Serializer : HandWrittenCodable<DashboardWidgetConfig>("DashboardWidgetConfig") {
        override fun init(c: KeyedDecodingContainer) = DashboardWidgetConfig(
            id = c.decode<String>("id"),
            visible = c.decode<Boolean>("visible"),
            tileVisible = c.decodeIfPresent<Boolean>("tileVisible"),
            order = c.decode<Int>("order"),
            pinned = c.tryDecode<Boolean>("pinned"),
        )

        override fun encode(value: DashboardWidgetConfig, c: KeyedEncodingContainer) {
            c.encode(value.id, "id")
            c.encode(value.visible, "visible")
            c.encodeIfPresent(value.tileVisible, "tileVisible")
            c.encode(value.order, "order")
            c.encodeIfPresent(value.pinned, "pinned")
        }
    }
}

/** The widget ids of the server and the kinds they stand for. */
object DashboardWidgetId {
    const val weight = "weight"
    const val bp = "bp"
    const val pulse = "pulse"
    const val bodyFat = "bodyFat"
    const val mood = "mood"
    const val medications = "medications"
    const val sleep = "sleep"
    const val steps = "steps"
    const val glucose = "glucose"
    const val totalBodyWater = "totalBodyWater"
    const val boneMass = "boneMass"
    const val bpInTarget = "bpInTarget"
    const val oxygenSaturation = "oxygenSaturation"
    const val achievements = "achievements"
    const val vo2Max = "vo2Max"
    const val recentWorkouts = "recentWorkouts"
    const val restingHeartRate = "restingHeartRate"
    const val hrv = "hrv"
    const val walkingSpeed = "walkingSpeed"
    const val walkingAsymmetry = "walkingAsymmetry"
    const val walkingStepLength = "walkingStepLength"
    const val bmi = "bmi"
    const val bodyTemperature = "bodyTemperature"
    const val walkingDoubleSupport = "walkingDoubleSupport"
    const val respiratoryRate = "respiratoryRate"
    const val audioExposureEnvironment = "audioExposureEnvironment"
    const val audioExposureHeadphone = "audioExposureHeadphone"
    const val painNRS = "painNRS"
    const val gripStrength = "gripStrength"
    const val waistCircumference = "waistCircumference"
    const val waistToHeight = "waistToHeight"

    /** Null for a widget that is no metric: medications, blood pressure in range, achievements, workouts, and one nobody here knows. */
    fun metricKind(forId: String): MetricKind? = when (forId) {
        weight -> MetricKind.weight
        bp -> MetricKind.bloodPressure
        pulse -> MetricKind.pulse
        bodyFat -> MetricKind.bodyFat
        mood -> MetricKind.mood
        sleep -> MetricKind.sleep
        steps -> MetricKind.steps
        glucose -> MetricKind.glucose
        totalBodyWater -> MetricKind.bodyWater
        boneMass -> MetricKind.boneMass
        oxygenSaturation -> MetricKind.spo2
        vo2Max -> MetricKind.vo2Max
        restingHeartRate -> MetricKind.restingHeartRate
        hrv -> MetricKind.hrv
        walkingSpeed -> MetricKind.walkingSpeed
        walkingAsymmetry -> MetricKind.walkingAsymmetry
        walkingStepLength -> MetricKind.walkingStepLength
        walkingDoubleSupport -> MetricKind.walkingDoubleSupport
        respiratoryRate -> MetricKind.respiratoryRate
        audioExposureEnvironment -> MetricKind.audioExposureEnvironment
        audioExposureHeadphone -> MetricKind.audioExposureHeadphone
        bmi -> MetricKind.bmi
        bodyTemperature -> MetricKind.bodyTemperature
        painNRS -> MetricKind.painNRS
        gripStrength -> MetricKind.gripStrength
        waistCircumference -> MetricKind.waistCircumference
        waistToHeight -> MetricKind.waistToHeight
        medications, bpInTarget, achievements, recentWorkouts -> null
        else -> null
    }

    /** The way back. Null for a kind that has no tile: it shows in the list of readings and on its own page. */
    fun id(forMetricKind: MetricKind): String? = when (forMetricKind) {
        MetricKind.weight -> weight
        MetricKind.bloodPressure -> bp
        MetricKind.pulse -> pulse
        MetricKind.bodyFat -> bodyFat
        MetricKind.mood -> mood
        MetricKind.sleep -> sleep
        MetricKind.steps -> steps
        MetricKind.glucose -> glucose
        MetricKind.bodyWater -> totalBodyWater
        MetricKind.boneMass -> boneMass
        MetricKind.spo2 -> oxygenSaturation
        MetricKind.bodyTemperature -> bodyTemperature
        MetricKind.vo2Max -> vo2Max
        MetricKind.restingHeartRate -> restingHeartRate
        MetricKind.hrv -> hrv
        MetricKind.walkingSpeed -> walkingSpeed
        MetricKind.walkingAsymmetry -> walkingAsymmetry
        MetricKind.walkingStepLength -> walkingStepLength
        MetricKind.walkingDoubleSupport -> walkingDoubleSupport
        MetricKind.respiratoryRate -> respiratoryRate
        MetricKind.audioExposureEnvironment -> audioExposureEnvironment
        MetricKind.audioExposureHeadphone -> audioExposureHeadphone
        MetricKind.bmi -> bmi
        MetricKind.painNRS -> painNRS
        MetricKind.gripStrength -> gripStrength
        MetricKind.waistCircumference -> waistCircumference
        MetricKind.waistToHeight -> waistToHeight
        // A new kind has no tile until someone gives it one: DashboardLayoutVectorTest holds every kind against iOS.
        else -> null
    }
}

/** The two questions the grid asks of a layout, answered once. */
data class WidgetOrderLookup(
    /** Lower comes first. An id that is not here goes to the end. */
    val orderById: Map<String, Int>,
    /** False hides the tile. An id that is not here is shown. */
    val visibilityById: Map<String, Boolean>,
) {
    constructor(widgets: List<DashboardWidgetConfig>) :
        this(orderById = widgets.associate { it.id to it.order }, visibilityById = widgets.associate { it.id to it.effectiveTileVisible })
}
