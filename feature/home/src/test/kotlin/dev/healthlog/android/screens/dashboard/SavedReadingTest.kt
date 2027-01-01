package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.Measurement
import dev.healthlog.android.models.MeasurementValue
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.create
import dev.healthlog.android.screens.HomeCapture
import dev.healthlog.android.screens.HomeStack
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The form for a value is a sheet over the start page. What it saved stands there without a pull. */
class SavedReadingTest(private val variant: CaptureVariant) : HomeCapture(variant) {
    @Test
    fun `a saved reading is on the start page at once`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val world = HomeWorld()
        val store = world.container.overview.dashboardStore
        fun pulse() = store.summary?.metrics?.firstOrNull { it.kind == MetricKind.pulse }?.latestValue
        drive({ HomeStack(world.container) }) {
            waitFor { pulse() == 64.0 }
            world.pulse = 77.0
            Task { world.container.measurementsRepo.create(Measurement(id = "reading", kind = MetricKind.pulse, recordedAt = HLClock.now(), value = MeasurementValue.Scalar(77.0))) }
            waitFor { pulse() == 77.0 }
        }
    }
}
