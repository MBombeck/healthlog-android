package dev.healthlog.android.services

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/**
 * How many seconds something that goes by itself stays: what the person set in
 * the system ("Time to take action"), and half a minute at least for somebody
 * who hears the page. It is read out, and the way back is found after that.
 */
class AccessibilityReadingTime(context: Context) : (Double) -> Double {
    private val manager = context.getSystemService(AccessibilityManager::class.java)

    override fun invoke(seconds: Double): Double {
        val millis = (seconds * 1000).toInt()
        val chosen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            manager.getRecommendedTimeoutMillis(millis, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)
        } else {
            millis
        }
        return maxOf(chosen / 1000.0, if (manager.isTouchExplorationEnabled) heardSeconds else 0.0)
    }

    private companion object {
        const val heardSeconds = 30.0
    }
}
