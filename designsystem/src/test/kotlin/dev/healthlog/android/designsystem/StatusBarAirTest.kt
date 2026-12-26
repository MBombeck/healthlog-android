package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The bar of a page and of a cover both ask this, so no button touches a status bar of 24 dp. */
class StatusBarAirTest {
    @Test
    fun `under a low status bar the buttons keep their distance, under the tall one of the pictures nothing moves`() {
        assertEquals(listOf(0.dp, 6.dp, 6.dp, 0.dp, 0.dp), listOf(0.dp, 24.dp, 43.dp, 44.dp, 62.dp).map(NavigationBarMetrics::air))
    }
}
