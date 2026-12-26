package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.MovementCapture
import dev.healthlog.android.screens.MovementWorld
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Test

/** The records in every state, the picture that is shared and the celebration. */
class PersonalRecordsCapture(variant: CaptureVariant) : MovementCapture(variant) {
    private fun records(name: String, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) = page(name, MoreRoute.personalRecords, world, before)

    private fun ComposeContentTestRule.waitForStreaks(world: MovementWorld) = waitFor { world.container.overview.personalRecordsStore.enrichedRecords.any { it.base.externalId?.startsWith("streak:") == true } }

    @Test
    fun records() {
        records("personal-records") { waitForStreaks(it) }
    }

    @Test
    fun comparison() {
        records("personal-records-comparison") {
            waitForStreaks(it)
            show("records.comparison.rhr")
        }
    }

    @Test
    fun comparisonSource() {
        records("personal-records-source") {
            waitForStreaks(it)
            tap("records.comparison.rhr")
            waitForTag("benchmark.source.references")
        }
    }

    @Test
    fun loading() {
        records("personal-records-loading", MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.asked.any { it.path.startsWith("/api/personal-records") } } }
    }

    @Test
    fun empty() {
        records("personal-records-empty", MovementWorld(MovementWorld.Mode.empty)) { waitForTag("personalRecords.empty") }
    }

    @Test
    fun failed() {
        records("personal-records-failed", MovementWorld(MovementWorld.Mode.broken)) { world -> waitFor { world.container.overview.personalRecordsStore.let { it.error != null && !it.isLoading } } }
    }

    private val best = enriched(recordOf(value = 72.4), MetricKind.weight, previous = 74.0)

    /** 1080 pixels wide on any phone; here it is made to fit. */
    @Test
    fun shareImage() {
        capture("personal-records-share-image", before = {}) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Box(Modifier.scale(0.9f)) { RecordShareSurface(best, UnitPreferences.standard) } }
        }
    }

    @Test
    fun celebration() {
        capture("records-celebration", before = { waitForTag("records.celebration") }) {
            var isShown by remember { mutableStateOf(true) }
            if (isShown) CelebrationOverlay(best, UnitPreferences.standard) { isShown = false }
        }
    }
}
