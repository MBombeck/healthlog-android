package dev.healthlog.android.screens.environment

import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Test

/** The surroundings: home, coverage and travels, and the movement and the weather of one day. */
class EnvironmentCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.environment

    @Test
    fun filled() {
        page("environment", route) {
            waitForTag("environment.home")
            waitForTag("environment.movement.day")
        }
    }

    @Test
    fun filledEnd() {
        page("environment-end", route) {
            waitForTag("environment.weather.flags")
            show("environment.attribution")
        }
    }

    /** The rest of the page is there, only the places could not be read. */
    @Test
    fun movementFailed() {
        val world = HealthRecordWorld().apply { overrides["GET /api/dawarich/status"] = 500 to """{"data":null,"error":"down"}""" }
        page("environment-movement-failed", route, world) { show("environment.movement.failed") }
    }

    @Test
    fun empty() {
        page("environment-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { world -> waitFor { world.container.environmentStore.hasLoaded } }
    }

    @Test
    fun off() {
        page("environment-off", route, HealthRecordWorld(HealthRecordWorld.Mode.off)) { world -> waitFor { world.container.environmentStore.isDisabled } }
    }

    @Test
    fun failed() {
        page("environment-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { world -> waitFor { world.container.environmentStore.lastError != null } }
    }

    /** Without a day of movement the weather has a section of its own. */
    @Test
    fun weatherAlone() {
        val world = HealthRecordWorld().apply { overrides["GET /api/dawarich/status"] = 200 to """{"data":{"connected":false},"error":null}""" }
        page("environment-weather", route, world) { show("environment.weather.day") }
    }
}
