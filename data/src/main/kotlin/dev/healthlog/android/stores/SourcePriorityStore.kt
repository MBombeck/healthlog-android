package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.SourcePriorityDTO
import dev.healthlog.android.repositories.SourcePriorityRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized

/** The order of the sources. A change counts at once and goes back when the server refuses. */
class SourcePriorityStore(private val repo: SourcePriorityRepository) : LogoutClearable {
    var ladder: SourcePriorityDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        error = null
        try {
            reporting({ error = it }) { ladder = repo.fetch() }
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    override fun clearOnLogout() {
        ladder = null
        error = null
        isLoading = false
        isSaving = false
        repo.invalidateCache()
    }

    suspend fun updateLadder(forMetric: String, to: List<String>): Boolean {
        val previous = ladder
        val next = (previous ?: SourcePriorityDTO()).replacingLadder(forMetric, to)
        ladder = next
        return persist(next, rollbackTo = previous)
    }

    suspend fun resetToDefaults(): Boolean {
        val previous = ladder
        val next = canonicalMetricKeys.fold(previous ?: SourcePriorityDTO()) { ladder, key -> ladder.replacingLadder(key, defaultLadder(forMetric = key)) }
        ladder = next
        return persist(next, rollbackTo = previous)
    }

    private suspend fun persist(payload: SourcePriorityDTO, rollbackTo: SourcePriorityDTO?): Boolean {
        isSaving = true
        error = null
        try {
            var saved = false
            reporting({
                ladder = rollbackTo
                error = it
            }) {
                ladder = repo.update(payload)
                saved = true
            }
            return saved
        } finally {
            isSaving = false
        }
    }

    /** Only the metrics the server names, in the order of the app. */
    val metricEntries: List<SourcePriorityRow>
        get() {
            val ladder = ladder ?: return emptyList()
            return canonicalMetricKeys.mapNotNull { key -> ladder.ladder(forMetric = key)?.let { SourcePriorityRow(key, label(forMetricKey = key), it) } }
        }

    companion object {
        private val labels = linkedMapOf(
            "steps" to "Steps",
            "activeEnergy" to "Active energy",
            "walkingRunningDistance" to "records.metric.walkingRunningDistance",
            "flightsClimbed" to "Flights climbed",
            "sleep" to "Sleep",
            "weight" to "Weight",
            "bloodPressure" to "Blood pressure",
            "pulse" to "Pulse",
            "bodyFat" to "Body fat",
            "bodyTemperature" to "records.metric.bodyTemperature",
            "spo2" to "Oxygen saturation",
            "hrv" to "Heart rate variability",
            "restingHeartRate" to "Resting heart rate",
            "respiratoryRate" to "Respiratory rate",
            "skinTemperature" to "Skin temperature",
            "vo2Max" to "VO₂ max",
            "recovery" to "Recovery",
            "stress" to "Stress",
            "sleepDebt" to "sources.metric.sleepDebt",
        )
        val canonicalMetricKeys: List<String> = labels.keys.toList()

        fun label(forMetricKey: String): String = labels[forMetricKey] ?: forMetricKey.replaceFirstChar { it.uppercase() }

        fun defaultLadder(forMetric: String): List<String> = when (forMetric) {
            "steps", "activeEnergy", "walkingRunningDistance", "flightsClimbed" -> listOf("APPLE_HEALTH", "WITHINGS", "FITBIT", "MANUAL")
            "sleep", "hrv", "restingHeartRate", "respiratoryRate" -> listOf("WHOOP", "FITBIT", "APPLE_HEALTH", "WITHINGS")
            "weight" -> listOf("WITHINGS", "APPLE_HEALTH", "MANUAL", "WHOOP", "FITBIT")
            "pulse", "bodyFat", "bodyTemperature" -> listOf("WITHINGS", "APPLE_HEALTH", "MANUAL", "FITBIT")
            "spo2" -> listOf("WITHINGS", "WHOOP", "FITBIT", "APPLE_HEALTH", "MANUAL")
            "skinTemperature" -> listOf("WITHINGS", "WHOOP", "FITBIT", "APPLE_HEALTH")
            "vo2Max" -> listOf("WITHINGS", "APPLE_HEALTH", "FITBIT", "MANUAL")
            "recovery" -> listOf("WHOOP", "COMPUTED")
            "stress" -> listOf("OURA", "COMPUTED")
            "sleepDebt" -> listOf("WHOOP", "OURA", "POLAR", "COMPUTED")
            "bloodPressure" -> listOf("WITHINGS", "APPLE_HEALTH", "MANUAL")
            else -> listOf("APPLE_HEALTH", "WITHINGS", "MANUAL")
        }

        internal const val garminLadderMinimumServerVersion = "1.47.0"

        /** An older server refuses a ladder with a name it does not know. */
        fun offeredSourceTokens(defaults: UserDefaults = UserDefaults.standard): List<String> {
            if (!KnownServerVersion.isAtLeast(garminLadderMinimumServerVersion, defaults = defaults)) return canonicalSourceTokens
            val polar = canonicalSourceTokens.indexOf("POLAR")
            return canonicalSourceTokens.toMutableList().apply { add(polar + 1, "GARMIN") }
        }

        val canonicalSourceTokens: List<String> =
            listOf("APPLE_HEALTH", "WITHINGS", "WHOOP", "FITBIT", "OURA", "POLAR", "NIGHTSCOUT", "STRAVA", "MANUAL", "IMPORT")
    }
}

data class SourcePriorityRow(val metricKey: String, val label: String, val sources: List<String>) {
    val id: String
        get() = metricKey

    companion object {
        /** A name of a brand, or a key of the catalogue. */
        fun displayLabel(forSource: String): String {
            val token = forSource.uppercase()
            return verbatimSourceLabels[token] ?: if (token == "EXTERNAL") localized("measurement.source.external") else localized("measurement.source.unknown")
        }

        fun localizedLabel(forSource: String): String = when (forSource.uppercase()) {
            "MANUAL" -> localized("Manual")
            "IMPORT" -> localized("Import")
            "COMPUTED" -> localized("Computed")
            else -> displayLabel(forSource)
        }

        private val verbatimSourceLabels = mapOf(
            "APPLE_HEALTH" to "Apple Health",
            "WITHINGS" to "Withings",
            "WHOOP" to "WHOOP",
            "FITBIT" to "Fitbit",
            "GOOGLE_HEALTH" to "Google Health",
            "STRAVA" to "Strava",
            "OURA" to "Oura",
            "POLAR" to "Polar",
            "NIGHTSCOUT" to "Nightscout",
            "HEALTH_CONNECT" to "Health Connect",
            "GARMIN" to "Garmin",
            "TELEGRAM" to "Telegram",
            "MCP" to "MCP",
            "MANUAL" to "Manual",
            "IMPORT" to "Import",
            "COMPUTED" to "Computed",
        )

        fun iconName(forSource: String): String = sourceIcons[forSource.uppercase()] ?: "circle.dashed"

        private val sourceIcons = mapOf(
            "APPLE_HEALTH" to "heart.fill",
            "WITHINGS" to "scalemass.fill",
            "WHOOP" to "bolt.heart.fill",
            "FITBIT" to "figure.run",
            "STRAVA" to "figure.outdoor.cycle",
            "OURA" to "circle.circle.fill",
            "POLAR" to "heart.circle.fill",
            "NIGHTSCOUT" to "drop.fill",
            "HEALTH_CONNECT" to "link.circle.fill",
            "GARMIN" to "watch.analog",
            "MANUAL" to "hand.tap.fill",
            "IMPORT" to "square.and.arrow.down.fill",
            "COMPUTED" to "function",
        )
    }
}

// inlined: mutating: replacingLadder of the model
