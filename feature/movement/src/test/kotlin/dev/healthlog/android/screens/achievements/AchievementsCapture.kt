package dev.healthlog.android.screens.achievements

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import dev.healthlog.android.screens.MovementCapture
import dev.healthlog.android.screens.MovementWorld
import dev.healthlog.android.screens.tap
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.testing.capture.CaptureVariant
import org.junit.Test

/** The badges in every state, and an earned, an open and a secret one. */
class AchievementsCapture(variant: CaptureVariant) : MovementCapture(variant) {
    private fun badges(name: String, world: MovementWorld = MovementWorld(), before: ComposeContentTestRule.(MovementWorld) -> Unit) = page(name, MoreRoute.achievements, world, before)

    @Test
    fun badges() {
        badges("achievements") { waitForTag("achievements.badge.bp-green-30") }
    }

    @Test
    fun earned() {
        badges("achievement-earned") {
            tap("achievements.badge.intake-total-50")
            waitForTag("AchievementDetailSheet.share")
        }
    }

    @Test
    fun open() {
        badges("achievement-open") { tap("achievements.badge.bp-green-30") }
    }

    @Test
    fun secret() {
        badges("achievement-secret") { tap("achievements.badge.hidden-night-owl") }
    }

    @Test
    fun loading() {
        badges("achievements-loading", MovementWorld(MovementWorld.Mode.silent)) { world -> waitFor { world.container.overview.achievementsStore.isLoading } }
    }

    @Test
    fun empty() {
        badges("achievements-empty", MovementWorld(MovementWorld.Mode.empty)) { waitForTag("achievements.empty") }
    }

    @Test
    fun failed() {
        badges("achievements-failed", MovementWorld(MovementWorld.Mode.broken)) { world -> waitFor { world.container.overview.achievementsStore.error != null } }
    }
}
