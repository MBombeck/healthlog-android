package dev.healthlog.android.app

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], application = Application::class)
class SystemBarsTests {
    /** The clock and the battery are dark on a light page, also after the phone turned its own theme or was turned itself. */
    @Test
    fun `the signs of the system follow the last theme that was chosen`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        fun signsAreDark() = WindowCompat.getInsetsController(activity.window, activity.window.decorView).run { isAppearanceLightStatusBars to isAppearanceLightNavigationBars }
        for (isDark in listOf(true, false, true, false)) {
            activity.window.drawSystemBars(isDark)
            assertEquals("at once", !isDark to !isDark, signsAreDark())
            val changed = Configuration(activity.resources.configuration).apply { uiMode = uiMode xor Configuration.UI_MODE_NIGHT_MASK }
            activity.window.decorView.dispatchConfigurationChanged(changed)
            activity.onConfigurationChanged(changed)
            assertEquals("after a change of the configuration", !isDark to !isDark, signsAreDark())
        }
    }
}
