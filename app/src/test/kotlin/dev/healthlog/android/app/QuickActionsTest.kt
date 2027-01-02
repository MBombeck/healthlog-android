package dev.healthlog.android.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.graphics.Color
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.symbolBitmap
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.screens.measure.MeasureSheetView
import dev.healthlog.android.util.InMemoryUserDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28, 36], application = Application::class)
class QuickActionsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the icon offers three things to log, in the order of the picker`() {
        HLQuickAction.register(context)
        val shortcuts = context.getSystemService(ShortcutManager::class.java).dynamicShortcuts.sortedBy { it.rank }
        assertEquals(listOf("measurement", "medication", "mood"), shortcuts.map { it.id.substringAfterLast('.') })
        assertTrue(shortcuts.none { it.shortLabel.isNullOrBlank() })
        assertEquals("each comes back as itself", HLQuickAction.entries, shortcuts.map { HLQuickAction.of(it.intent) })
    }

    @Test
    fun `it is read once, and nothing else is taken for it`() {
        val intent = Intent(HLQuickAction.mood.shortcutType)
        assertEquals(HLQuickAction.mood, HLQuickAction.of(intent))
        assertNull(HLQuickAction.of(intent))
        assertNull(HLQuickAction.of(null))
        assertNull(HLQuickAction.of(Intent(Intent.ACTION_MAIN)))
        assertNull(HLQuickAction.of(Intent("dev.healthlog.app.quickaction.later")))
    }

    @Test
    fun `a measurement begins with what was logged last`() {
        val defaults = InMemoryUserDefaults()
        assertEquals(MetricKind.bloodPressure, MeasureSheetView.lastKind(defaults))
        defaults.set(MetricKind.weight.rawValue, forKey = "measure.lastKind")
        assertEquals(MetricKind.weight, MeasureSheetView.lastKind(defaults))
        defaults.set(MetricKind.steps.rawValue, forKey = "measure.lastKind")
        assertEquals("steps are not typed", MetricKind.bloodPressure, MeasureSheetView.lastKind(defaults))
    }

    @Test
    fun `the symbol stands in the middle, inside of what every launcher shows`() {
        for (name in listOf("list.bullet.rectangle", "pills.fill", "face.smiling")) {
            val side = 324
            val bitmap = symbolBitmap(context.resources, name, side, 0.3f, ComposeColor.White, ComposeColor.Black)
            val lit = (0 until side).flatMap { y -> (0 until side).filter { x -> Color.red(bitmap.getPixel(x, y)) > 128 }.map { x -> x to y } }
            assertTrue("$name is drawn", lit.isNotEmpty())
            assertEquals("$name across", side / 2f, (lit.minOf { it.first } + lit.maxOf { it.first }) / 2f, side * 0.03f)
            assertEquals("$name down", side / 2f, (lit.minOf { it.second } + lit.maxOf { it.second }) / 2f, side * 0.03f)
        }
    }
}
