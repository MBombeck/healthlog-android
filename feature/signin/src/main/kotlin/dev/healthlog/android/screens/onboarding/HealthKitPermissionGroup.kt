package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.repositories.CategoryAssignmentMap
import dev.healthlog.android.util.localized

/**
 * One row of what Health Connect is asked for. A row stands for several kinds
 * of values, so nobody has to read twelve lines of vital signs.
 */
data class HealthKitPermissionGroup(
    val id: String,
    val symbolName: String,
    val title: String,
    val directionLabel: String,
    /** The category the row stands in. The server can move categories, and the rows follow. */
    val categoryId: String,
) {
    companion object {
        /** In the order the page has until the server has answered. Made anew each time, because the words follow the language. */
        val onboardingDefaults: List<HealthKitPermissionGroup>
            get() {
                val read = localized("onboarding.healthkit.direction.read")
                return listOf(
                    HealthKitPermissionGroup("vitals.body", "scalemass", localized("onboarding.healthkit.row.body"), read, categoryId = "body"),
                    HealthKitPermissionGroup("vitals.bodyTemperature", "thermometer", localized("onboarding.healthkit.row.bodyTemperature"), read, categoryId = "vitals"),
                    HealthKitPermissionGroup("vitals.bloodPressure", "waveform.path.ecg", localized("onboarding.healthkit.row.bloodPressure"), read, categoryId = "vitals"),
                    HealthKitPermissionGroup("vitals.bloodGlucose", "drop.fill", localized("onboarding.healthkit.row.bloodGlucose"), read, categoryId = "metabolic"),
                    HealthKitPermissionGroup("vitals.spo2", "lungs.fill", localized("onboarding.healthkit.row.oxygenSaturation"), read, categoryId = "vitals"),
                    HealthKitPermissionGroup("cardio.pulse", "heart.fill", localized("onboarding.healthkit.row.pulse"), read, categoryId = "cardiovascular"),
                    HealthKitPermissionGroup("activity.steps", "figure.walk", localized("onboarding.healthkit.row.activity"), read, categoryId = "activity"),
                    HealthKitPermissionGroup("sleep", "bed.double.fill", localized("onboarding.healthkit.row.sleep"), read, categoryId = "sleep"),
                    HealthKitPermissionGroup("nutrition", "fork.knife", localized("onboarding.healthkit.row.nutrition"), read, categoryId = "metabolic"),
                )
            }

        /** The rows in the order of the server's categories; within one the order above stays. A category the server does not know comes last. */
        fun ordered(by: CategoryAssignmentMap, groups: List<HealthKitPermissionGroup> = onboardingDefaults): List<HealthKitPermissionGroup> {
            val categories = by.orderedCategories.map { it.id }
            return groups.sortedBy { group -> categories.indexOf(group.categoryId).takeIf { it >= 0 } ?: categories.size }
        }
    }
}

// omitted: audio, speaker.wave.3.fill, onboarding_healthkit_row_audio, daylight, sun.max.fill, onboarding_healthkit_row_daylight: Health Connect has neither the loudness around a person nor the time in daylight
// omitted: onboarding_healthkit_direction_readwrite: the app does not write into Health Connect yet, and says so
