package dev.healthlog.android.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import dev.healthlog.android.R
import dev.healthlog.android.cache.ReminderLog
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.Cadence
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationSchedule
import dev.healthlog.android.models.ScheduleEntry
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.services.DoseActionReceiver
import dev.healthlog.android.services.DoseReminders
import dev.healthlog.android.services.HealthLogHost
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ReminderSnapshot
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.UserDefaults
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class WidgetTestApplication : Application(), HealthLogHost {
    override val container: AppContainer get() = error("the widget needs no container")
    override val mainActivity: Class<out Activity> = MainActivity::class.java
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = WidgetTestApplication::class, qualifiers = "de-w400dp-h800dp-xxhdpi")
class NextDoseWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val zone = ZoneId.of("Europe/Berlin")
    private val words = Localized.catalogue

    @Before
    fun begin() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { context.resources }
        UserDefaults.standard = InMemoryUserDefaults()
        now("2026-12-23T07:00")
    }

    @After
    fun end() {
        runBlocking { DoseReminders.of(context).clear() }
        HLClock.release()
        Localized.catalogue = words
    }

    private fun now(text: String) = HLClock.hold(LocalDateTime.parse(text).atZone(zone).toInstant(), zone)

    private fun load() = runBlocking {
        val times = listOf(TimeOfDay(8, 0), TimeOfDay(20, 0))
        val schedule = MedicationSchedule(entries = listOf(ScheduleEntry(cadence = Cadence.Daily, timesOfDay = times, windowStart = times.first(), reminderGraceMinutes = 120)))
        val medication = Medication(id = "med-1", name = "Ramipril Hexal", dose = "5 mg", startsOn = Instant.parse("2026-01-01T00:00:00Z"), schedule = schedule)
        DoseReminders.of(context).update(ReminderSnapshot("user-1", zone, listOf(medication), emptyList(), HLClock.now()))
    }

    private fun shown(asked: String? = null, on: Context = context): View {
        val dose = DoseReminders.of(context).nextDose()
        val parent = FrameLayout(on)
        return NextDoseWidget.views(on, dose, asked).apply(on, parent)
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.take(): TextView = findViewById(R.id.widget_take)

    @Test
    fun `without a reminder it leads into the app and says no more`() {
        val view = shown()
        assertEquals("Nächste Erinnerung", view.text(R.id.widget_title))
        assertEquals(View.GONE, view.take().visibility)
        picture("none", view)
    }

    @Test
    fun `the next dose with its day, and the button once it is due`() {
        load()
        val before = shown()
        assertEquals("Ramipril Hexal", before.text(R.id.widget_name))
        assertEquals("Mi 08:00, 5 mg", before.text(R.id.widget_when).replace("Mi.", "Mi"))
        assertEquals(View.GONE, before.take().visibility)
        picture("next", before)
        now("2026-12-23T08:00")
        DoseReminders.of(context).rearm(ReminderLog.Cause.alarm)
        val due = shown()
        assertEquals("Einnehmen", due.take().text.toString())
        picture("due", due)
        for ((name, change) in mapOf<String, (Configuration) -> Unit>("dark" to { it.uiMode = Configuration.UI_MODE_NIGHT_YES }, "large" to { it.fontScale = 2f })) {
            picture("due-$name", shown(on = context.createConfigurationContext(Configuration(context.resources.configuration).also(change))))
        }
    }

    @Test
    fun `without the server for hours the heading says of when it is, also with a large font`() {
        load()
        now("2026-12-23T08:00")
        DoseReminders.of(context).rearm(ReminderLog.Cause.alarm)
        now("2026-12-23T12:00")
        val large = context.createConfigurationContext(Configuration(context.resources.configuration).also { it.fontScale = 2f })
        for ((name, on) in mapOf("old" to context, "old-large" to large)) {
            val view = shown(on = on)
            assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_title).visibility)
            assertEquals("Stand Mi 07:00", view.text(R.id.widget_title).replace("Mi.", "Mi"))
            picture(name, view)
        }
    }

    @Test
    fun `the first touch only asks, the second one records`() {
        load()
        now("2026-12-23T08:00")
        DoseReminders.of(context).rearm(ReminderLog.Cause.alarm)
        val key = checkNotNull(DoseReminders.of(context).nextDose()).key
        val sent = { shadowOf(context as Application).broadcastIntents.lastOrNull()?.component?.className }
        shown().take().performClick()
        assertEquals(NextDoseWidget::class.java.name, sent())
        val asked = shown(asked = key)
        assertEquals("Nochmal tippen", asked.take().text.toString())
        picture("asked", asked)
        asked.take().performClick()
        assertEquals(DoseActionReceiver::class.java.name, sent())
        assertEquals("a question about another dose is none about this one", "Einnehmen", shown(asked = "other").take().text.toString())
    }

    /** Two by two cells of a phone. */
    private fun picture(name: String, view: View) {
        val density = context.resources.displayMetrics.density
        val side = (170 * density).toInt()
        view.measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY))
        view.layout(0, 0, side, side)
        val bitmap = createBitmap(side, side).also { view.draw(Canvas(it)) }
        File("build/reports/widget-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for (id in listOf(R.id.widget_title, R.id.widget_name, R.id.widget_when)) {
            val text = view.findViewById<TextView>(id).takeIf { it.visibility == View.VISIBLE } ?: continue
            assertTrue("$name: the whole of ${text.text} shows", text.layout.height <= text.height && (0 until text.layout.lineCount).all { text.layout.getEllipsisCount(it) == 0 })
        }
        val button = view.take()
        if (button.visibility == View.VISIBLE) assertTrue("$name: the button stands inside", button.bottom <= side && button.height >= (47 * density).toInt())
    }
}
