package dev.healthlog.android.designsystem

import android.content.res.Resources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What stands under `corrected` in port/strings-android.json, as the app says it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CorrectedTextsTest {
    private val resources: Resources
        get() = RuntimeEnvironment.getApplication().resources

    private fun text(key: String, vararg arguments: Any) = resources.localized(key, arguments.toList())

    @Test
    @Config(qualifiers = "ru")
    fun `a dose nobody took is not one skipped on purpose`() {
        assertEquals("Не принято" to "Пропущено", text("med.dose.state.missed") to text("med.dose.state.skipped"))
        assertEquals("За 30 дней не приняты 2 дозы.", text("med.compliance.missed.some %lld %lld", 30, 2))
        assertEquals("За 21 день не принята 1 доза.", text("med.compliance.missed.some %lld %lld", 21, 1))
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a noun follows its number`() {
        assertEquals(
            listOf("Каждые 2 недели", "Каждые 5 недель", "Каждую 21 неделю"),
            listOf(2, 5, 21).map { text("Every %d weeks", it) },
        )
        assertEquals("Из Withings за последние 3 дня", text("insights.provenance %@ %lld", "Withings", 3))
        assertEquals("Удалить 21 измерение?", text("Delete %lld measurements?", 21))
    }

    @Test
    @Config(qualifiers = "ru")
    fun `a fasting glucose says so, and a menstruation is no span of time`() {
        assertEquals("Глюкоза натощак", text("labs.catalog.fasting-glucose"))
        assertEquals("Менструация", text("cycle.legend.period"))
    }

    @Test
    @Config(qualifiers = "b+zh+Hans")
    fun `in Chinese as well`() = assertNotEquals("周期", text("cycle.legend.period"))

    @Test
    @Config(qualifiers = "de")
    fun `one suspected seizure is one`() {
        assertEquals("1 Verdachtsfall ist aufgeführt, aber nicht mitgezählt.", text("seizures.summary.suspected %lld", 1))
        assertEquals("2 Verdachtsfälle sind aufgeführt, aber nicht mitgezählt.", text("seizures.summary.suspected %lld", 2))
    }
}
