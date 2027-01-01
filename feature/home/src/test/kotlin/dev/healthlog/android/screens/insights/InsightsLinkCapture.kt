package dev.healthlog.android.screens.insights

import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.HomeWorld
import dev.healthlog.android.stores.loadAvailability
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A tile of the start page leads to the page of its metric, whatever of the insights is there by then. */
class InsightsLinkCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val weight = InsightsTabSelection.Metric(MetricKind.weight)

    /** [ids] in the strip, as the person ordered them. */
    private fun layout(vararg ids: String) = ids.withIndex().joinToString(",", """{"version":1,"tiles":[""", "]}") { (order, id) -> """{"id":"$id","order":$order,"visible":true}""" }

    private fun ComposeContentTestRule.waitUntilShown(model: InsightsPagerModel) = waitUntil(10_000) {
        waitForIdle()
        model.selection == weight
    }

    /** The insights know their pages already, and the one asked for is far from the first: its pill carries the mark. */
    @Test
    fun markedPill() {
        val order = layout("overview", "blood-pressure", "sleep", "pulse", "resting-pulse", "steps", "weight")
        val world = HomeWorld { path, query -> if (path == "/api/insights/layout") order else InsightsAnswers.of(path, query) }
        runBlocking {
            world.container.overview.insightsLayoutStore.load()
            world.container.bodyData.measurementsStore.loadAvailability()
        }
        world.container.appRouter.selectInsightsMetric(MetricKind.weight)
        val model = InsightsPagerModel()
        val screen = capture("insights-link", before = {
            waitUntilShown(model)
            // The page says what this world has no answer for, once it has asked.
            waitUntil(20_000) { onAllNodesWithTag("hl.errorBanner").fetchSemanticsNodes().isNotEmpty() }
        }) { InsightsStack(world.container, model) }
        val pill = screen.elements.single { it.id == "insights.tabStrip.pill.weight" }.frame
        val picture = BitmapFactory.decodeFile(File("build/outputs/captures/insights-link/${variant.name}.png").path)
        val scale = picture.width / screen.width.toDouble()
        // Inside the capsule, before its first letter: the ink of the capsule, or the page through it.
        val inside = picture.getPixel(((pill.x + 6) * scale).toInt(), ((pill.y + pill.height / 2) * scale).toInt())
        assertTrue("no mark on the pill: ${Integer.toHexString(inside)}", if (variant.dark) Color.luminance(inside) > 0.6 else Color.luminance(inside) < 0.2)
    }

    /** The first session after the sign-in: which readings there are is still being read. The page does not wait for it. */
    @Test
    fun beforeTheReadings() {
        val late = CountDownLatch(1)
        val world = HomeWorld { path, query ->
            if (path == "/api/analytics") late.await()
            InsightsAnswers.of(path, query)
        }
        world.container.appRouter.selectInsightsMetric(MetricKind.weight)
        val model = InsightsPagerModel()
        drive({ InsightsStack(world.container, model) }) {
            try {
                waitUntilShown(model)
                assertEquals(null, model.pendingMetricTarget)
            } finally {
                late.countDown()
                world.close()
            }
        }
    }
}
