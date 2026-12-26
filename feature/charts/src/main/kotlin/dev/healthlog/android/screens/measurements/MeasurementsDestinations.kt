package dev.healthlog.android.screens.measurements

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.custommetrics.CustomMetricDetailScreen
import dev.healthlog.android.screens.custommetrics.CustomMetricValuesScreen
import dev.healthlog.android.screens.custommetrics.CustomMetricsListScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CustomMetricRoute
import dev.healthlog.android.stores.MeasurementListRoute
import dev.healthlog.android.stores.MeasurementsRoute
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.customMetricsStore
import dev.healthlog.android.stores.measurementsStore
import dev.healthlog.android.stores.openSettings

fun isMeasurementsRoute(route: Any): Boolean = route is MeasurementsRoute || route is MeasurementListRoute || route is CustomMetricRoute

/** The readings and the metrics of a person's own, on whichever stack they were opened. iOS pushes each page where its row stands. */
@Composable
fun MeasurementsDestinations(
    route: Any,
    container: AppContainer,
    path: SnapshotStateList<Any>,
    /** The form for a metric, or with null the picker of what to log. */
    logMeasurement: (MetricKind?) -> Unit,
) {
    val back = { path.pop() }
    val units = container.settingsStore.unitPreferences
    val ownMetrics = container.customMetricsStore
    when (route) {
        MeasurementsRoute.picker -> {
            val state = rememberPageStore("measurements") { MeasurementsPickerModelState(container.measurementsRepo, container.measurementsStore) }
            MeasurementsPickerScreen(
                state, units,
                MeasurementsPickerRoutes(
                    onBack = back, openList = { path += MeasurementListRoute(it) }, openCustomMetrics = { path += MeasurementsRoute.customMetrics }, logMeasurement = { logMeasurement(null) },
                ),
            )
        }
        MeasurementsRoute.customMetrics -> CustomMetricsListScreen(ownMetrics, onBack = back, openMetric = { path += CustomMetricRoute(it) })
        is MeasurementListRoute -> {
            val model = rememberPageStore("list") {
                MeasurementListModel(route.kind, container.measurementsRepo, container.measurementsStore, units = { container.settingsStore.unitPreferences })
            }
            val openHealthAccess = { container.appRouter.openSettings(SettingsRoute.appleHealthDetail) }
            MeasurementListScreen(model, units, MeasurementListRoutes(back, { logMeasurement(route.kind) }, openHealthAccess.takeIf { container.healthSync != null }))
        }
        is CustomMetricRoute -> if (route.showsAllValues) {
            CustomMetricValuesScreen(ownMetrics, route.id, onBack = back)
        } else {
            CustomMetricDetailScreen(ownMetrics, route.id, onBack = back, openValues = { path += route.copy(showsAllValues = true) })
        }
    }
}
