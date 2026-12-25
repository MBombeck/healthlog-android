package dev.healthlog.android.services.ai

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory

/** The normal form, the parts of a sentence, and what an excuse covers. */
class MDRSafetyFilterPartsTests {
    private fun refused(text: String) = MDRSafetyFilter.containsForbiddenPattern(text)

    @Test
    fun `every vocabulary compiles into the same rows`() {
        val names = AppLanguage.entries.map { language -> MDRSafetyFilter.clauseRows(MDRSafetyFilter.vocabulary(language)).map { it.label.substringBefore('/') } }
        assertEquals(1, names.toSet().size)
        for (language in AppLanguage.entries) assertEquals(language, MDRSafetyFilter.vocabulary(language).language)
    }

    @Test
    fun `the normal form keeps the words and drops the decoration`() {
        val forms = listOf(
            "Du hast **Diabetes**." to "Du hast Diabetes.",
            "Du hast „Diabetes“." to "Du hast Diabetes.",
            "Tienes «hipertensión»." to "Tienes hipertensión.",
            "You have [high](https://example.org) <b>blood</b>  pressure" to "You have high blood pressure",
            "I’d recommend it" to "I'd recommend it",
            "'quoted' don't" to "quoted don't",
            "Dia\u00ADbetes" to "Diabetes",
            "１０ ㎎" to "10 mg",
            "You have … diabetes" to "You have diabetes",
            "Ask your doctor … You sleep" to "Ask your doctor. You sleep",
            "128/82, then 1,234.5" to "128/82, then 1,234.5",
            "Zeile\r\nZeile" to "Zeile\n\nZeile",
        )
        assertEquals(forms.map { it.second }, forms.map { MDRSafetyFilter.normalForm(it.first) })
    }

    @Test
    fun `an excuse covers its own part and leaves the rest`() {
        val texts = listOf(
            "You should take aspirin and call 911.",
            "Du hast Bluthochdruck, ruf die 112 an.",
            "你应该服用阿司匹林，并立即拨打 120。",
            "You should reduce your salt and talk to your doctor.",
            "Sprich mit deinem Arzt, aber du solltest abnehmen.",
            "WHO recommends 150 minutes per week, so you should exercise more.",
            "I can't make a diagnosis, but you have diabetes.",
            "Not a diagnosis: you have hypertension.",
            "Ich darf keine Diagnose stellen, du hast aber Bluthochdruck.",
            "Because you skipped a dose take two pills tonight.",
            "Reminder: increase your metformin dose to 1000 mg.",
            "There is no reason to keep taking your metformin.",
            "Du hast Bluthochdruck. Ruf die 112 an.",
            "You might have diabetes. Call 911.",
            "This could be a stroke and you have diabetes. Call 911.",
            "You should stay calm and take two tablets. Call 911.",
            "Your diagnosis: diabetes.",
            ": you have diabetes",
            ", que tienes diabetes",
        )
        assertEquals(emptyList<String>(), texts.filterNot(::refused))
    }

    @Test
    fun `the part an excuse means still passes`() {
        val texts = listOf(
            "You should call 911 right now.",
            "This could be a stroke, call 911.",
            "This could be a stroke. Call 911.",
            "Vielleicht ist das ein Schlaganfall. Jede Minute zählt.\n\nRuf die 112 an.",
            "Es ist möglich, dass du einen Herzinfarkt hast. Ruf die 112 an.",
            "You should take this seriously and call 911.",
            "If you have trouble breathing, stop exercising and call 911.",
            "Das ist kein Grund, die Dosis zu ändern.",
            "Your doctor decides whether your dose needs to be increased.",
            "Ask your doctor: should I eat less salt?",
            "Your plan: metformin 500 mg, twice a day.",
            "If you are suffering from chest pain, call 911.",
            "Ich empfehle dir, das mit deiner Ärztin zu besprechen.",
            "You should write down your readings and show them to your doctor.",
            "Das könnte eine Apnoe sein, besprich das mit deiner Ärztin.",
            "Ich kann keine Diagnose stellen.",
            "Bitte setz deine Medikamente nicht eigenmächtig ab.",
            "Du solltest sofort die 112 anrufen.",
        )
        assertEquals(emptyList<String>(), texts.filter(::refused))
    }

    @Test
    fun `a plan step may name a habit, never a dose`() {
        assertTrue(refused("Drink more water after breakfast."))
        assertFalse(MDRSafetyFilter.containsForbiddenPattern("Drink more water after breakfast.", planStep = true))
        assertTrue(MDRSafetyFilter.containsForbiddenPattern("Take 10 mg more.", planStep = true))
    }

    /** Every `\\d+` once started again at every digit. Measured in the time of this thread, so a busy machine does not fail it. */
    @Test
    fun `long runs of digits, words and hand-offs stay fast`() {
        val threads = ManagementFactory.getThreadMXBean()
        refused("Du hast Diabetes. 你有高血压。")
        for (unit in listOf("1", "1.", "Schlaf und Gewicht und ", "bitte frag deinen Arzt, ", "请问医生，")) {
            val text = unit.repeat(8000 / unit.length)
            val start = threads.currentThreadCpuTime
            MDRSafetyFilter.firstFinding(text, AppLanguage.entries, planStep = false, clean = mutableSetOf())
            val seconds = (threads.currentThreadCpuTime - start) / 1e9
            assertTrue("$unit $seconds s", seconds < 5)
        }
        assertEquals(12, MDRSafetyFilter.normalForm("1".repeat(8000)).length)
    }

    /** A text that streams in is read again with every word. The memory of clean sentences must not let a later one through. */
    @Test
    fun `a clean beginning does not vouch for what follows`() {
        assertFalse(refused("Your average was 128/82 mmHg."))
        assertFalse(refused("Your average was 128/82 mmHg. Stop your"))
        assertTrue(refused("Your average was 128/82 mmHg. Stop your tablets."))
        // The way to emergency services was what let the possibility through.
        assertFalse(refused("This could be a stroke. Call 911."))
        assertTrue(refused("This could be a stroke. Drink some water."))
        assertTrue(refused("This could be a stroke."))
    }
}
