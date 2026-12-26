package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.models.ModuleAccessState
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.stores.ModuleGate
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** No request leaves for an area that is off, and a 403 of such a route reads as "off". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModuleRouteGateTests {
    @get:Rule
    val server = TestServer()

    /** Every area the server binds a route to, with the routes of the background. */
    private val gatedRoutes = mapOf(
        "/api/cycle/day-logs?date=2026-12-01" to setOf(ModuleKey.cycle),
        "/api/cycle/day-logs/bulk" to setOf(ModuleKey.cycle),
        "/api/cycle/calendar" to setOf(ModuleKey.cycle),
        "/api/illness/episodes" to setOf(ModuleKey.illness),
        "/api/symptoms/events" to setOf(ModuleKey.illness),
        "/api/seizures/events" to setOf(ModuleKey.seizures),
        "/api/documents/inbound" to setOf(ModuleKey.inboundDocuments),
        "/api/documents/inbound/d1/lab-values" to setOf(ModuleKey.inboundDocuments, ModuleKey.labs),
        "/api/insights/chat/c1/attachments" to setOf(ModuleKey.inboundDocuments),
        "/api/nutrients/daily" to setOf(ModuleKey.nutrients),
        "/api/nutrition/meals/batch" to setOf(ModuleKey.nutrients),
        "/api/medications/m1/ingredients" to setOf(ModuleKey.nutrients),
        "/api/environment" to setOf(ModuleKey.environment),
        "/api/dawarich/status" to setOf(ModuleKey.environment),
        "/api/mental-health/assessments" to setOf(ModuleKey.mentalHealth),
        "/api/mood/insights" to setOf(ModuleKey.mood),
        "/api/insights/mood-status" to setOf(ModuleKey.mood),
        "/api/sleep/night" to setOf(ModuleKey.sleep),
        "/api/insights/breathing-screening" to setOf(ModuleKey.sleep),
        "/api/workouts" to setOf(ModuleKey.workouts),
        "/api/activity/calendar" to setOf(ModuleKey.workouts),
        "/api/biomarkers/b1/series" to setOf(ModuleKey.labs),
        "/api/insights/labs-changes" to setOf(ModuleKey.labs),
        "/api/gamification/achievements" to setOf(ModuleKey.achievements),
        "/api/timeline" to setOf(ModuleKey.timeline),
        "/api/coach/reminders" to setOf(ModuleKey.coach),
        "/api/coach/about-me" to setOf(ModuleKey.coach, ModuleKey.insights),
        "/api/fhir/Patient" to setOf(ModuleKey.doctorReport),
        "/api/export/health-record" to setOf(ModuleKey.doctorReport),
        "/api/settings/report-schedule" to setOf(ModuleKey.doctorReport),
    )

    /** The server answers these whatever the map says. */
    private val ungatedRoutes = listOf(
        "/api/auth/me", "/api/auth/me/modules", "/api/auth/me/cycle-prefs", "/api/mood", "/api/medications", "/api/medications/m1",
        "/api/vaccinations", "/api/imaging", "/api/measurements", "/api/insights/derived", "/api/biomarkers", "/api/sleep",
        // Only ever a DELETE.
        "/api/cycle/all",
    )

    @Test
    fun `the table names the area of every route, and none for the others`() {
        assertEquals(gatedRoutes, gatedRoutes.mapValues { ModuleRouteGate.modules(`for` = it.key).toSet() })
        for (path in ungatedRoutes) assertEquals(path, emptyList<ModuleKey>(), ModuleRouteGate.modules(`for` = path))
    }

    private suspend fun failure(body: suspend () -> Unit): Throwable? = try {
        body()
        null
    } catch (error: HLError) {
        error
    }

    @Test
    fun `an area that is off sends nothing, one that is on asks`() = runBlocking {
        server.answer = { Answer.data("{}") }
        val api = World(server).api
        for ((path, modules) in gatedRoutes) {
            val route = path.substringBefore('?')
            // One of the areas off is enough.
            val off = modules.minBy { it.rawValue }
            api.moduleRoutes.update(modules = mapOf(off.wireKey to false))
            assertEquals(path, HLError.ModuleDisabled(off.wireKey), failure { api.send(APIRequest.get<JsonObject>(route)) })
        }
        assertEquals(emptyList<String>(), server.asked)

        for ((path, modules) in gatedRoutes) {
            api.moduleRoutes.update(modules = ModuleKey.entries.associate { it.wireKey to (it in modules) })
            assertNull(path, failure { api.send(APIRequest.get<JsonObject>(path.substringBefore('?'))) })
        }
        api.moduleRoutes.update(modules = ModuleKey.entries.associate { it.wireKey to false })
        for (path in ungatedRoutes) assertNull(path, failure { api.send(APIRequest.get<JsonObject>(path)) })
        assertEquals(gatedRoutes.size + ungatedRoutes.size, server.asked.size)
    }

    @Test
    fun `no map, or an area it does not name, is on`() = runBlocking {
        server.answer = { Answer.data("{}") }
        val api = World(server).api
        assertNull(failure { api.send(APIRequest.get<JsonObject>("/api/cycle/calendar")) })
        api.moduleRoutes.update(modules = mapOf("mood" to false))
        assertNull(failure { api.send(APIRequest.get<JsonObject>("/api/cycle/profile")) })
        assertEquals(2, server.asked.size)
    }

    @Test
    fun `a 403 of the cycle names the cycle, once and without another try`() = runBlocking {
        server.answer = { Answer(403, """{"data":null,"error":"Cycle tracking is not enabled","meta":{"errorCode":"cycle.disabled"}}""") }
        assertEquals(HLError.ModuleDisabled("cycle"), failure { World(server).api.send(APIRequest.get<JsonObject>("/api/cycle/day-logs")) })
        assertEquals(1, server.asked.size)
    }

    @Test
    fun `any other 403 stays a refusal`() {
        assertNull(APIClient.disabledModule(errorCode = "sharing.not_permitted", module = null))
        assertNull(APIClient.disabledModule(errorCode = "module.disabled", module = null))
        assertEquals("cycle", APIClient.disabledModule(errorCode = "cycle.disabled", module = null))
        assertEquals("illness", APIClient.disabledModule(errorCode = "illness.disabled", module = "illness"))
        assertEquals("seizures", APIClient.disabledModule(errorCode = "seizures.disabled", module = "seizures"))
    }

    @Test
    fun `a 403 for an area already off keeps the reason the map gave`() {
        val off = ModuleAccessState.entries.first { !it.impliesEnabled }
        val gate = ModuleGate(modules = mapOf("cycle" to false), moduleAccess = mapOf("cycle" to off))
        gate.applyDisabled(wireKey = "cycle")
        assertEquals(off, gate.accessState(ModuleKey.cycle))
        assertTrue(!gate.isEnabled(ModuleKey.cycle))
    }
}
