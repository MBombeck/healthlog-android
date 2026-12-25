package dev.healthlog.android.screens.settings

import androidx.compose.ui.platform.UriHandler
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent

/**
 * An area that this app does not have yet. The person's own server has it in
 * the browser, so the way there is never a dead end. Has no counterpart on iOS;
 * each entry goes when its screen comes.
 */
enum class WebArea(internal val path: String) {
    labs("/labs"),
    imaging("/imaging"),
    visits("/care?view=visits"),
    documents("/documents"),
    nutrients("/insights/nutrients"),
    mentalWellbeing("/mental-wellbeing"),
    checkups("/care"),
    achievements("/achievements"),
    workouts("/insights/workouts"),
    shareWithDoctor("/settings/sharing"),
    injectionSites("/settings/modules/medications"),
    settingsNotifications("/settings/notifications"),
    settingsLayout("/settings/layout"),
    settingsCoach("/settings/ai"),
    ;

    /** Null while there is no server. */
    fun url(server: ConfiguredServerSnapshot): String? = server.baseURL?.appendingPathComponent(path)?.absoluteString
}

fun UriHandler.open(area: WebArea, server: ConfiguredServerSnapshot) {
    area.url(server)?.let(::openUri)
}
