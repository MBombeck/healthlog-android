package dev.healthlog.android.models

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **No surface works out the next dose itself.** The rule is [MedicationNextDose].
 * A page that asked the plan alone named a dose that had been taken before.
 */
class NextDoseGuardTests {
    /** The rule, the engine, and the plan of the alarms, which leaves out every settled dose. */
    private val mayAskThePlan = setOf("MedicationNextDose.kt", "MedicationRecurrenceEngine.kt", "MedicationReminderClock+Plan.kt", "DoseAlarmPlan.kt")

    /** The rule and what grades by the date. The last two get the medication after [MedicationNextDose.settling]. */
    private val mayReadTheDate = setOf("MedicationNextDose.kt", "MedicationRecurrenceEngine.kt", "MedicationWindowStatus.kt", "MedicationHeroNextDose.kt")

    private val sources: List<Pair<String, String>> by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { it.resolve("settings.gradle.kts").exists() }
        root.walkTopDown().onEnter { it.name != "build" && !it.name.startsWith(".") }
            .filter { it.extension == "kt" && "/src/main/" in it.path }
            .map { file -> file.name to file.readLines().filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") }.joinToString("\n") }
            .toList()
            .also { assertTrue("the scan reads the sources", it.size > 500) }
    }

    private fun offenders(pattern: String, allowed: Set<String>): List<String> {
        val regex = Regex(pattern)
        return sources.filter { (name, code) -> name !in allowed && regex.containsMatchIn(code) }.map { it.first }.sorted()
    }

    @Test
    fun `only the rule and the alarms ask the plan for an occurrence`() =
        assertEquals(emptyList<String>(), offenders("""MedicationRecurrenceEngine\s*\.nextOccurrence\(""", mayAskThePlan))

    @Test
    fun `the date of a medication is read by the rule and by what gets the settled one`() =
        assertEquals(emptyList<String>(), offenders("""\b(medication|med|it)\.nextDueAt\b""", mayReadTheDate))

    @Test
    fun `card and page get the settled medication`() {
        for (name in listOf("ActiveMedicationsSection.kt", "MedicationDetailScreen.kt")) {
            assertTrue(name, sources.any { (file, code) -> file == name && "settlingNextDose(" in code && "settledDoses = " in code })
        }
    }
}
