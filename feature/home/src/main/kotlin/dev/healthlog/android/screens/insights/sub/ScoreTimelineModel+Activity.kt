package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.util.localized

/** The name of one of the two parts of the activity in "Calculation" (server 1.51); null for every other key. */
fun ScoreTimelineModel.Companion.activityPartName(key: String): String? = when (key) {
    "ACTIVITY_STEPS" -> localized("Steps")
    "ACTIVITY_EXERCISE" -> localized("Exercise minutes")
    else -> null
}
