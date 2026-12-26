package dev.healthlog.android.services

import dev.healthlog.android.models.ModuleKey

/**
 * No request to an area that is off. The server refuses each of them with a
 * 403; asking anyway costs a request and, in the background, the same refusal
 * again the next time. [APIClient] asks here first and throws what the server
 * would have answered, so every caller keeps the handling it has.
 *
 * Only an explicit false closes a route: no map and no entry both mean on.
 * May be read and written from any thread.
 */
class ModuleRouteGate(modules: Map<String, Boolean>? = null) {
    @Volatile
    private var state: Map<String, Boolean>? = modules

    /** Null on sign-out. */
    fun update(modules: Map<String, Boolean>?) {
        state = modules
    }

    fun isOff(key: ModuleKey): Boolean = state?.get(key.wireKey) == false

    /** The area that keeps [for] from going out, or null. */
    fun blockingModule(`for`: String): ModuleKey? {
        val map = state
        return modules(`for`).firstOrNull { map?.get(it.wireKey) == false }
    }

    companion object {
        /**
         * The areas the server checks for a path, without its query. Areas that
         * only hide their pages (vaccinations, imaging, medications, glucose)
         * and the routes that name theirs in the query keep answering.
         */
        fun modules(`for`: String): List<ModuleKey> {
            val route = `for`.takeWhile { it != '?' && it != '#' }
            // Deleting what was noted before the tracking was switched off. Whether that is allowed is for the server to say.
            if (route == "/api/cycle/all") return emptyList()
            val found = mutableListOf<ModuleKey>()
            for ((prefix, module) in prefixes) if (matches(route, prefix) && module !in found) found += module
            if (route.startsWith("/api/biomarkers/") && route.endsWith("/series")) found += ModuleKey.labs
            if (route.startsWith("/api/medications/") && "/ingredients" in route) found += ModuleKey.nutrients
            if (route.startsWith("/api/documents/inbound/") && route.endsWith("/lab-values")) found += ModuleKey.labs
            if (route.startsWith("/api/insights/chat/") && "/attachments" in route) found += ModuleKey.inboundDocuments
            return found
        }

        private fun matches(route: String, prefix: String): Boolean = route == prefix || route.startsWith("$prefix/")

        private val prefixes: List<Pair<String, ModuleKey>> = listOf(
            "/api/cycle" to ModuleKey.cycle,
            "/api/illness" to ModuleKey.illness,
            "/api/symptoms" to ModuleKey.illness,
            "/api/seizures" to ModuleKey.seizures,
            "/api/documents/inbound" to ModuleKey.inboundDocuments,
            "/api/insights/chat/fenced" to ModuleKey.inboundDocuments,
            "/api/nutrients" to ModuleKey.nutrients,
            "/api/nutrition/meals" to ModuleKey.nutrients,
            "/api/environment" to ModuleKey.environment,
            "/api/dawarich" to ModuleKey.environment,
            "/api/mental-health" to ModuleKey.mentalHealth,
            "/api/mood/analytics" to ModuleKey.mood,
            "/api/mood/insights" to ModuleKey.mood,
            "/api/mood/linked-context" to ModuleKey.mood,
            "/api/mood/prognosis" to ModuleKey.mood,
            "/api/insights/mood-status" to ModuleKey.mood,
            "/api/sleep/night" to ModuleKey.sleep,
            "/api/sleep/rating" to ModuleKey.sleep,
            "/api/sleep/rhythm" to ModuleKey.sleep,
            "/api/insights/breathing-screening" to ModuleKey.sleep,
            "/api/workouts" to ModuleKey.workouts,
            "/api/activity/calendar" to ModuleKey.workouts,
            "/api/export/workouts" to ModuleKey.workouts,
            "/api/insights/labs-changes" to ModuleKey.labs,
            "/api/gamification/achievements" to ModuleKey.achievements,
            "/api/timeline" to ModuleKey.timeline,
            "/api/coach" to ModuleKey.coach,
            "/api/coach/about-me" to ModuleKey.insights,
            "/api/insights/coach/facts" to ModuleKey.coach,
            "/api/export/health-record" to ModuleKey.doctorReport,
            "/api/fhir" to ModuleKey.doctorReport,
            "/api/settings/report-schedule" to ModuleKey.doctorReport,
        )
    }
}
