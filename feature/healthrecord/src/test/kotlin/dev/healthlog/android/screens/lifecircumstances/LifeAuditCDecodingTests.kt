package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.lifecircumstances.AuditCResult
import dev.healthlog.android.models.lifecircumstances.LifeCircumstances
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.LifeCircumstancesFixtures
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `LifeAuditCDecodingTests.swift`: the result stands as the server scored it, and a wording this version cannot show is not offered. */
class LifeAuditCDecodingTests : HealthRecordTest() {
    private val female = """{"value":4,"sex":"female","source":"S3_ALCOHOL_DE","sourceLabel":"S3-Leitlinie","sourceUrl":"https://example.org/audit"}"""

    private fun result(cutoff: String = female, above: String = "true") =
        """{"id":"a-1","takenAt":"2026-10-01T08:00:00.000Z","items":[2,1,1],"totalScore":4,"locale":"de","cutoff":$cutoff,"aboveCutoff":$above,"validatedLocale":true}"""

    private fun instrument(items: Int = 3, optionValue: Int = 4, stem: String = "Stem"): String {
        val one = """{"stem":"$stem","options":[{"value":0,"label":"Never"},{"value":$optionValue,"label":"Daily"}]}"""
        return """{"items":[${List(items) { one }.joinToString(",")}],"locale":"de","validatedLocale":true,"standardDrink":"One drink.","attribution":"WHO."}"""
    }

    private val history = """{"id":"a-1","takenAt":"2026-10-01T08:00:00.000Z","totalScore":4},{"id":"a-0","takenAt":"2025-01-01T08:00:00.000Z","totalScore":9}"""

    private fun block(latest: String = result(), history: String = this.history, instrument: String = instrument()) =
        """{"latest":$latest,"history":[$history],"offerDue":false,"instrument":$instrument}"""

    private fun decode(block: String?): LifeCircumstances = LifeCircumstancesFixtures.decode(LifeCircumstancesFixtures.payload(emptyList(), auditC = block))

    private fun latest(cutoff: String = female, above: String = "true"): AuditCResult = checkNotNull(decode(block(result(cutoff, above))).auditC?.latest)

    @Test
    fun `an older server has no questionnaire, and the page loads all the same`() {
        val without = decode(null)
        assertNull(without.auditC)
        assertEquals(10.5, without.derived.packYears?.value)
        val with = checkNotNull(decode(block()).auditC)
        assertEquals(listOf("a-1" to 4, "a-0" to 9), with.history.map { it.id to it.totalScore })
        val instrument = checkNotNull(with.instrument)
        assertEquals(3, instrument.items.size)
        assertEquals(listOf("de", "One drink.", "WHO."), listOf(instrument.locale, instrument.standardDrink, instrument.attribution))
    }

    @Test
    fun `the verdict is the server's, never a comparison of ours`() {
        assertEquals(localized("life.auditC.result.above %lld", 4), AuditCResultBlock.verdict(latest()))
        assertEquals("four against four, and the server says below", localized("life.auditC.result.below %lld", 4), AuditCResultBlock.verdict(latest(above = "false")))
        assertNull("a cut-off without a verdict says nothing", AuditCResultBlock.verdict(latest(above = "null")))
    }

    @Test
    fun `without a sex in the profile only the sum stands there`() {
        val latest = latest(cutoff = "null", above = "null")
        assertEquals(AuditCResult.Cutoff.NoSex, latest.cutoff)
        assertEquals(localized("life.auditC.result.noCutoff"), AuditCResultBlock.verdict(latest))
        val odd = latest(cutoff = """{"value":"four"}""")
        assertEquals("one that cannot be read claims nothing about a sex", AuditCResult.Cutoff.Unreadable, odd.cutoff)
        assertNull(AuditCResultBlock.verdict(odd))
    }

    @Test
    fun `a wording of another shape is not offered, the rest stays`() {
        for (broken in listOf(instrument(items = 2), instrument(optionValue = 5), instrument(stem = ""), "null")) {
            val auditC = checkNotNull(decode(block(instrument = broken)).auditC)
            assertNull(broken, auditC.instrument)
            assertEquals(4 to 2, auditC.latest?.totalScore to auditC.history.size)
        }
    }

    @Test
    fun `a broken row is skipped and an unreadable result is absent, never a zero`() {
        val rows = """{"id":"a-1","takenAt":"2026-10-01T08:00:00.000Z","totalScore":4},{"id":"broken"},{"id":"a-2","takenAt":"2024-01-01T08:00:00.000Z","totalScore":0}"""
        val auditC = checkNotNull(decode(block(latest = """{"id":"x"}""", history = rows)).auditC)
        assertEquals(listOf("a-1", "a-2"), auditC.history.map { it.id })
        assertNull(auditC.latest)
    }
}
