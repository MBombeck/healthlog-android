package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.screens.HealthRecordCapture
import dev.healthlog.android.screens.HealthRecordWorld
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Test

/** The answers about the life of a person, section by section, and the questionnaire about alcohol. */
class LifeCircumstancesCapture(variant: CaptureVariant) : HealthRecordCapture(variant) {
    private val route = MoreRoute.lifeCircumstances

    @Test
    fun answered() {
        page("life", route) { waitForTag("life.section.tobacco") }
    }

    @Test
    fun unanswered() {
        page("life-empty", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) { waitForTag("life.section.tobacco") }
    }

    @Test
    fun failed() {
        page("life-failed", route, HealthRecordWorld(HealthRecordWorld.Mode.broken)) { waitForTag("life.loadFailed") }
    }

    @Test
    fun off() {
        page("life-off", route, HealthRecordWorld(HealthRecordWorld.Mode.off)) { waitForTag("life.disabled") }
    }

    private fun section(key: String, end: String? = null) {
        page("life-$key", route) {
            tap("life.section.$key.header")
            show(end ?: "life.section.$key.header")
        }
    }

    @Test
    fun tobacco() = section("tobacco")

    @Test
    fun activity() = section("activity")

    @Test
    fun work() = section("work")

    @Test
    fun habits() = section("habits")

    @Test
    fun goals() = section("goals")

    @Test
    fun alcoholResult() = section("alcohol", end = "life.auditC.result")

    @Test
    fun alcoholForm() {
        page("life-alcohol-form", route, HealthRecordWorld(HealthRecordWorld.Mode.empty)) {
            tap("life.section.alcohol.header")
            tap("life.auditC.start")
            tap("life.auditC.item.0.option.2")
            show("life.auditC.item.0")
        }
    }

    @Test
    fun screening() {
        page("life-screening", route) { show("life.screening") }
    }
}
