package dev.healthlog.android.screens.nutrition

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.screens.MovementCapture
import dev.healthlog.android.screens.MovementWorld
import dev.healthlog.android.screens.NutrientRoute
import dev.healthlog.android.screens.press
import dev.healthlog.android.screens.show
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.nutrientStore
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.util.localized
import org.junit.Test

/** The nutrients, one of them and the energy balance, in every state. */
class NutritionCapture(variant: CaptureVariant) : MovementCapture(variant) {
    private fun list(name: String, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) = page(name, MoreRoute.nutrients, world, before)

    private fun detail(name: String, code: NutrientCode = NutrientCode.magnesium, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) =
        page(name, NutrientRoute(code), world, before)

    @Test
    fun list() {
        list("nutrients") { waitForTag("nutrients.energyBalance.row") }
    }

    @Test
    fun listEnd() {
        list("nutrients-end") {
            waitForTag("nutrients.energyBalance.row")
            show("nutrients.row.caffeine")
        }
    }

    @Test
    fun loading() {
        list("nutrients-loading", MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.container.nutrientStore.isLoading } }
    }

    @Test
    fun empty() {
        list("nutrients-empty", MovementWorld(MovementWorld.Mode.empty)) { world -> waitFor { world.asked.any { it.path.startsWith("/api/nutrients?") } && !world.container.nutrientStore.isLoading } }
    }

    @Test
    fun switchedOff() {
        list("nutrients-switched-off", MovementWorld(nutrition = false)) { waitForTag("nutrients.optIn.enable") }
    }

    @Test
    fun failed() {
        list("nutrients-failed", MovementWorld(MovementWorld.Mode.broken)) { world -> waitFor { world.asked.any { it.path.startsWith("/api/nutrients") } && !world.container.nutrientStore.isLoading } }
    }

    @Test
    fun detail() {
        detail("nutrient-magnesium") { waitForTag("nutrients.detail.personalTarget.progress") }
    }

    @Test
    fun detailHistory() {
        detail("nutrient-history") { show("chart.card") }
    }

    /** Only a limit, no own target and no source. */
    @Test
    fun caffeine() {
        detail("nutrient-caffeine", NutrientCode.caffeine) { waitForTag("chart.card") }
    }

    @Test
    fun detailLoading() {
        detail("nutrient-loading", world = MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.asked.any { it.path.startsWith("/api/nutrients/daily") } } }
    }

    @Test
    fun detailFailed() {
        detail("nutrient-failed", world = MovementWorld(MovementWorld.Mode.broken)) { world ->
            waitFor { world.container.nutrientStore.let { it.lastError != null && it.loadingDaily.isEmpty() } }
            onNodeWithText(localized("nutrients.detail.empty.title")).assertExists()
        }
    }

    @Test
    fun target() {
        detail("nutrient-target") {
            waitForTag("nutrients.detail.personalTarget.progress")
            press("nutrients.detail.personalTarget.edit")
            waitForTag("nutrients.target.editor.value")
        }
    }

    @Test
    fun chart() {
        detail("nutrient-chart") {
            waitForTag("nutrients.detail.personalTarget.progress")
            press("nutrients.detail.fullscreen")
        }
    }

    @Test
    fun energyBalance() {
        list("energy-balance") {
            tap("nutrients.energyBalance.row")
            waitForTag("nutrients.energyBalance.headline")
        }
    }

    @Test
    fun energyBalanceMissing() {
        val world = MovementWorld()
        world.overrides["GET /api/nutrients/energy-balance"] = 200 to
            """{"data":{"windowDays":30,"days":[{"day":"2026-11-29","intakeKcal":2000,"restingKcal":null,"restingEstimated":false,"activeKcal":null,"expenditureKcal":null,"balanceKcal":null,"trendKcal":null,"partial":false}],"summary":{"daysWithBalance":0},"estimateGaps":["height","sex"]},"error":null}"""
        list("energy-balance-missing", world) {
            tap("nutrients.energyBalance.row")
            waitForTag("nutrients.energyBalance.missing")
        }
    }
}
