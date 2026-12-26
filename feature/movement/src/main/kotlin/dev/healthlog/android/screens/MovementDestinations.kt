package dev.healthlog.android.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.screens.achievements.AchievementsScreen
import dev.healthlog.android.screens.nutrition.EnergyBalanceModel
import dev.healthlog.android.screens.nutrition.EnergyBalanceScreen
import dev.healthlog.android.screens.nutrition.NutrientDetailScreen
import dev.healthlog.android.screens.nutrition.NutrientListScreen
import dev.healthlog.android.screens.personalrecords.PersonalRecordsScreen
import dev.healthlog.android.screens.workouts.WorkoutDetailView
import dev.healthlog.android.screens.workouts.WorkoutRoute
import dev.healthlog.android.screens.workouts.WorkoutsScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.nutrientStore
import dev.healthlog.android.stores.workoutsStore

/** One nutrient on a stack. */
data class NutrientRoute(val code: NutrientCode)

private val movementRoutes: Set<Any> = setOf(MoreRoute.workouts, MoreRoute.nutrients, MoreRoute.personalRecords, MoreRoute.achievements)

/** Whether [MovementDestinations] has a page for [route]. */
fun isMovementRoute(route: Any): Boolean = route is WorkoutRoute || route is NutrientRoute || route in movementRoutes

/** The workouts, the nutrients, the records and the badges, on whichever stack they were opened. iOS pushes each page where its row stands. */
@Composable
fun MovementDestinations(route: Any, container: AppContainer, path: SnapshotStateList<Any>, openMetric: (MetricKind) -> Unit) {
    // `dismiss()`: a page that is gone, because a deletion took longer than the reader stayed, takes no other one along.
    val back = LocalDismiss.current
    when (route) {
        MoreRoute.workouts -> WorkoutsScreen(container.workoutsStore, back) { path += WorkoutRoute(it) }
        is WorkoutRoute -> WorkoutDetailView(container.workoutsStore, route.workout, (container.authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess, back)
        MoreRoute.nutrients -> {
            val balance = rememberPageStore("energyBalance") { EnergyBalanceModel() }
            NutrientListScreen(
                container.nutrientStore, balance, container.bodyData.energyBalanceRepo::read, back,
                openEnergyBalance = { path += PushedPage { EnergyBalanceScreen(balance, onBack = LocalDismiss.current) } },
                openNutrient = { path += NutrientRoute(it) },
            )
        }
        is NutrientRoute -> NutrientDetailScreen(route.code, container.nutrientStore, back)
        MoreRoute.personalRecords -> PersonalRecordsScreen(container.overview.personalRecordsStore, container.settingsStore.unitPreferences, back, openMetric = openMetric)
        MoreRoute.achievements -> AchievementsScreen(container.overview.achievementsStore, back)
        else -> error("no page for $route")
    }
}
