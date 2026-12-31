package dev.healthlog.android.repositories

import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.timeIntervalSince
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/**
 * Which kind of value belongs to which category, by `GET /api/measurement-categories`.
 * Kept ten minutes. Without an answer the last one stands in, and before the
 * first one what the app brings along: whoever asks always gets a map.
 */
class MeasurementCategoriesRepository(
    private val api: APIClientProtocol,
    /** Seconds. */
    private val cacheTTL: Double = 600.0,
    private val clock: () -> Instant = HLClock::now,
) {
    private var cached: CategoryAssignmentMap? = null
    private var cachedAt: Instant? = null

    suspend fun categoryMap(): CategoryAssignmentMap {
        val known = cached
        val since = cachedAt
        if (known != null && since != null && clock().timeIntervalSince(since) < cacheTTL) return known
        return try {
            fetchFromServer().also {
                cached = it
                cachedAt = clock()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            HLLog.api.warning("MeasurementCategoriesRepository fetch failed; falling back")
            cached ?: CategoryAssignmentMap.bundledFallback
        }
    }

    fun invalidateCache() {
        cached = null
        cachedAt = null
    }

    /** Whether an answer of the server is held. */
    val cacheState: Boolean
        get() = cached != null

    private suspend fun fetchFromServer(): CategoryAssignmentMap = api.send(APIRequest.get("/api/measurement-categories"))
}

@Serializable
data class CategoryAssignmentMap(
    val version: Int,
    val categories: List<Category>,
    /** The raw type to the id of its category. */
    val assignments: Map<String, String>,
) {
    @Serializable
    data class Category(val id: String, val labelKey: String, val order: Int)

    fun categoryId(forRawType: String): String? = assignments[forRawType]

    val orderedCategories: List<Category>
        get() = categories.sortedBy { it.order }

    fun rawTypes(inCategory: String): List<String> = assignments.filterValues { it == inCategory }.keys.sorted()

    companion object {
        val bundledFallback = CategoryAssignmentMap(
            version = 1,
            categories = listOf(
                Category("vitals", labelKey = "categories.vitals", order = 0),
                Category("body", labelKey = "categories.body", order = 1),
                Category("activity", labelKey = "categories.activity", order = 2),
                Category("sleep", labelKey = "categories.sleep", order = 3),
                Category("hearing", labelKey = "categories.hearing", order = 4),
                Category("environment", labelKey = "categories.environment", order = 5),
                Category("cardiovascular", labelKey = "categories.cardiovascular", order = 6),
                Category("metabolic", labelKey = "categories.metabolic", order = 7),
                Category("scores", labelKey = "categories.scores", order = 8),
            ),
            assignments = mapOf(
                "vitals" to listOf(
                    "BLOOD_PRESSURE_SYS", "BLOOD_PRESSURE_DIA", "PULSE", "OXYGEN_SATURATION", "BODY_TEMPERATURE", "RESPIRATORY_RATE", "PAIN_NRS", "PEAK_EXPIRATORY_FLOW",
                    "FEV1", "FVC", "INHALER_USAGE",
                ),
                "body" to listOf(
                    "WEIGHT", "BODY_FAT", "FAT_FREE_MASS", "FAT_MASS", "LEAN_BODY_MASS", "MUSCLE_MASS", "TOTAL_BODY_WATER", "BONE_MASS", "VISCERAL_FAT",
                    "BODY_MASS_INDEX", "WAIST_CIRCUMFERENCE", "WAIST_TO_HEIGHT", "BLEEDING_AFTER_MENOPAUSE", "MENOPAUSAL_STATE", "EXTRACELLULAR_WATER",
                    "INTRACELLULAR_WATER", "NERVE_RESPONSE_SCORE",
                ),
                "activity" to listOf(
                    "ACTIVITY_STEPS", "ACTIVE_ENERGY_BURNED", "FLIGHTS_CLIMBED", "WALKING_RUNNING_DISTANCE", "VO2_MAX", "WALKING_STEADINESS", "WALKING_SPEED",
                    "WALKING_STEP_LENGTH", "WALKING_ASYMMETRY", "WALKING_DOUBLE_SUPPORT", "FALL_COUNT", "SIX_MINUTE_WALK_DISTANCE", "STAIR_ASCENT_SPEED",
                    "STAIR_DESCENT_SPEED", "GRIP_STRENGTH", "WALKING_STEADINESS_EVENT", "ENERGY_EXPENDITURE_KJ", "EXERCISE_MINUTES", "STAND_MINUTES", "STAND_HOURS",
                    "MINDFUL_MINUTES", "BASAL_ENERGY_BURNED", "RUNNING_POWER", "RUNNING_SPEED", "RUNNING_STRIDE_LENGTH", "RUNNING_VERTICAL_OSCILLATION",
                    "RUNNING_GROUND_CONTACT_TIME", "CYCLING_DISTANCE", "ROWING_DISTANCE", "WHEELCHAIR_PUSHES", "WHEELCHAIR_DISTANCE", "ROWING_SPEED", "PHYSICAL_EFFORT",
                    "MODERATE_ACTIVITY_MINUTES", "VIGOROUS_ACTIVITY_MINUTES", "SCREEN_TIME", "SCREEN_TIME_EVENING", "PHONE_UNLOCKS",
                ),
                "sleep" to listOf(
                    "SLEEP_DURATION", "BREATHING_DISTURBANCES", "SLEEP_DISTURBANCE_COUNT", "SLEEP_SCORE", "BREATHING_DISTURBANCE_EVENT", "SLEEP_PERFORMANCE",
                    "SLEEP_EFFICIENCY", "SLEEP_CONSISTENCY", "SLEEP_NEED", "SLEEP_DEBT", "SLEEP_QUALITY_SELF",
                    "PAP_USAGE", "PAP_AHI", "PAP_LEAK", "PAP_PRESSURE",
                ),
                "scores" to listOf(
                    "ANS_CHARGE", "CARDIO_LOAD", "RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE", "DAY_STRAIN", "WORKOUT_STRAIN", "RESILIENCE", "PHQ9_SCORE",
                    "GAD7_SCORE", "WHO5_SCORE", "SCI_SCORE", "BODY_BATTERY", "STRESS_LEVEL", "TRAINING_READINESS", "ACUTE_TRAINING_LOAD", "STATE_OF_MIND_VALENCE",
                    "WORKOUT_EFFORT_SCORE", "ESTIMATED_WORKOUT_EFFORT_SCORE",
                ),
                "metabolic" to listOf(
                    "BODY_TEMPERATURE_DEVIATION", "BLOOD_GLUCOSE", "SKIN_TEMPERATURE", "WRIST_TEMPERATURE", "BLOOD_KETONES", "INSULIN_DELIVERY",
                ),
                "hearing" to listOf(
                    "AUDIO_EXPOSURE_ENV", "AUDIO_EXPOSURE_HEADPHONE", "AUDIO_EXPOSURE_EVENT",
                ),
                "environment" to listOf(
                    "TIME_IN_DAYLIGHT", "INDOOR_CO2", "INDOOR_TEMPERATURE", "INDOOR_HUMIDITY",
                ),
                "cardiovascular" to listOf(
                    "RESTING_HEART_RATE", "HEART_RATE_VARIABILITY", "PULSE_WAVE_VELOCITY", "VASCULAR_AGE", "WALKING_HEART_RATE_AVERAGE", "CARDIO_RECOVERY",
                    "AVERAGE_HEART_RATE", "MAX_HEART_RATE", "IRREGULAR_RHYTHM_NOTIFICATION", "HIGH_HEART_RATE_EVENT", "LOW_HEART_RATE_EVENT", "HRV_RMSSD", "AFIB_BURDEN",
                    "HYPERTENSION_EVENT", "LOW_CARDIO_FITNESS_EVENT",
                ),
            ).flatMap { (category, types) -> types.map { it to category } }.toMap(),
        )
    }
}
