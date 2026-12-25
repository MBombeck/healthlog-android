package dev.healthlog.android.screens.settings

import dev.healthlog.android.models.DashboardWidgetConfig
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rows of the tiles: what they are called, which there are, and what a move leaves alone. */
class DashboardCustomizationDisplayNameTests {
    @Test
    fun `no row is called by the id of its widget`() {
        val names = listOf("someBrandNewServerWidget", DashboardWidgetId.recentWorkouts, DashboardWidgetId.weight, DashboardWidgetId.medications, DashboardWidgetId.mood)
        assertEquals(
            listOf(localized("home.widget.unknown.title"), localized("home.widget.unknown.title"), MetricKind.weight.descriptor.title, localized("Medications"), localized("Mood")),
            names.map { DashboardCustomizationScreen.displayName(it) },
        )
    }

    private fun widget(id: String, order: Int, isShown: Boolean = true) = DashboardWidgetConfig(id = id, visible = true, order = order, tileVisible = isShown)

    private val layout = DashboardWidgetLayout(
        widgets = listOf(
            widget(DashboardWidgetId.weight, 0), widget(DashboardWidgetId.recentWorkouts, 1), widget(DashboardWidgetId.bp, 2), widget(DashboardWidgetId.steps, 3, isShown = false),
            widget(DashboardWidgetId.medications, 4), widget("someBrandNewServerWidget", 5, isShown = false),
        ),
    )

    @Test
    fun `only what the start page draws has a row`() {
        assertEquals(listOf("weight", "bp", "medications"), DashboardCustomizationScreen.visible(layout).map { it.id })
        assertEquals(listOf("steps"), DashboardCustomizationScreen.hidden(layout).map { it.id })
    }

    @Test
    fun `a move leaves every row of the web and every hidden one in its place`() = assertEquals(
        listOf("medications", "recentWorkouts", "weight", "steps", "bp", "someBrandNewServerWidget"),
        DashboardCustomizationScreen.moved(layout, listOf("medications", "weight", "bp")),
    )
}
