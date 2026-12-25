package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.BMIClassification
import dev.healthlog.android.models.BPClassification
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.ScreensTest
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the server said about the last 30 days. With the cases of `PulseRestingBandRuleTests`. */
class InsightsMetricStatusCardTests : ScreensTest() {
    private fun digest(body: String): ComprehensiveDigest = hlJson.decodeFromString("{$body}")

    private fun average(vararg means: Pair<String, Double>) =
        digest(""""summaries":{${means.joinToString(",") { (type, mean) -> """"$type":{"count":30,"avg30":$mean}""" }}}""")

    private fun target(type: String, share: Pair<Int, Int> = 24 to 30, average: Double? = 64.0, category: String? = "Im Zielbereich", colour: String = "var(--success)", isThin: Boolean = false) =
        hlJson.decodeFromString<InsightsTargetsResponseDTO.TargetItem>(
            """{"type":"$type","label":"x","current":62,"average30":$average,"trend":"stable","unit":"","range":${if (category == null) null else """{"min":50,"max":80}"""},
                "classification":${category?.let { """{"category":"$it","color":"$colour"}""" }},"source":"x","daysInRange7d":6,"daysLogged7d":7,"daysInRange30d":${share.first},
                "daysLogged30d":${share.second},"lastMetGoalAt":null,"streakDays":4,"insufficientData":$isThin,"consistency7d":[]}""",
        )

    private fun build(kind: MetricKind, digest: ComprehensiveDigest? = null, target: InsightsTargetsResponseDTO.TargetItem? = null, line: List<Double>? = null, server: Double? = null) =
        InsightsMetricStatusDescriptor.build(kind, digest, target, line, serverAverage30 = server)

    @Test
    fun `every metric has its card, and none of them without a word of the server`() {
        for (kind in MetricKind.entries) {
            val card = build(kind)
            assertEquals(kind.displayName, card.title)
            assertEquals(kind.rawValue, card.identifierSuffix)
            assertFalse("$kind", card.hasAnyContent)
        }
    }

    @Test
    fun `a target gives the chip, the range and the share of days`() {
        val card = build(MetricKind.restingHeartRate, average("RESTING_HEART_RATE" to 64.0), target("PULSE"))
        assertEquals("64", card.headlineValue)
        assertEquals("Im Zielbereich", card.chipLabel)
        assertEquals(HLBadge.Tone.success, card.chipTone)
        assertEquals(80, card.pctInTarget)
        assertNotNull(card.targetBandCaption)
        assertEquals(localized("30d"), card.inTargetWindowLabel)
        assertNull("too few days for a share", build(MetricKind.restingHeartRate, target = target("PULSE", 0 to 0, isThin = true)).pctInTarget)
    }

    @Test
    fun `the range of the resting pulse is not one of the pulse`() {
        val both = average("PULSE" to 81.0, "RESTING_HEART_RATE" to 71.0)
        val pulse = build(MetricKind.pulse, both, target("PULSE"), listOf(78.0, 84.0, 80.0))
        assertEquals("81", pulse.headlineValue)
        assertNull(pulse.pctInTarget)
        assertNull(pulse.targetBandCaption)
        assertNull(pulse.chipLabel)
        assertTrue(pulse.showsSparkline)
        assertEquals("71", build(MetricKind.restingHeartRate, both, target("PULSE")).headlineValue)
    }

    @Test
    fun `the line shows only where no share of days does, and from two values on`() {
        val five = listOf(420.0, 455.0, 480.0, 505.0, 510.0)
        val energy = average("ACTIVE_ENERGY_BURNED" to 480.0)
        assertTrue(build(MetricKind.activeEnergy, energy, line = five).showsSparkline)
        assertFalse(build(MetricKind.activeEnergy, energy, line = five.take(1)).showsSparkline)
        assertFalse(build(MetricKind.weight, average("WEIGHT" to 79.0), target("WEIGHT"), five).showsSparkline)
    }

    @Test
    fun `the blood pressure rests on the guideline of 2023 and its 90 days`() {
        val card = build(
            MetricKind.bloodPressure,
            digest(
                """"summaries":{"BLOOD_PRESSURE_SYS":{"avg30":128},"BLOOD_PRESSURE_DIA":{"avg30":82}},"bpClassification":"high_normal","bpPctInTarget":71,
                    "bpTargets":{"sysLow":120,"sysHigh":129,"diaLow":70,"diaHigh":79}""",
            ),
        )
        assertEquals("128/82", card.headlineValue)
        assertEquals(71, card.pctInTarget)
        assertEquals(localized("90d"), card.inTargetWindowLabel)
        assertEquals(MedicalSourceTopic.BloodPressureClassification, card.sourcesTopic)
        val spoken = InsightsMetricStatusCard.accessibilityLabel(card)
        for (part in listOf(card.title, card.chipLabel, card.chipCaption, card.guidelineCaption, "128/82")) assertTrue("$part in $spoken", checkNotNull(part) in spoken)
        assertFalse(". ." in InsightsMetricStatusCard.accessibilityLabel(build(MetricKind.pulse)))
    }

    @Test
    fun `the body mass index shows the mean of its row, never a latest value`() {
        val digest = digest(""""summaries":{"WEIGHT":{"avg30":78.5}},"bmi":17.9,"bmiClassification":"underweight"""")
        assertEquals("18,2", build(MetricKind.bmi, digest, target("BMI", average = 18.2, category = "Underweight")).headlineValue)
        val alone = build(MetricKind.bmi, digest)
        assertNull(alone.headlineValue)
        assertNotNull(alone.chipLabel)
        val child = build(MetricKind.bmi, digest, target("BMI", average = 17.1, category = null))
        assertNull("the record of a child has no class of adults", child.chipLabel)
        assertNotNull(child.headlineValue)
    }

    @Test
    fun `a class is no diagnosis, says so, and is never an alarm`() {
        val note = localized("insights.metric.statusCard.notADiagnosis")
        val cards = BPClassification.entries.associate { it.rawValue to build(MetricKind.bloodPressure, digest(""""bpClassification":"${it.rawValue}"""")) } +
            BMIClassification.entries.associate { it.rawValue to build(MetricKind.bmi, digest(""""bmi":24.2,"bmiClassification":"${it.rawValue}"""")) }
        for ((name, card) in cards) {
            assertTrue(name, card.chipTone != HLBadge.Tone.critical)
            if (card.chipLabel != null) assertEquals(name, note, card.chipCaption)
        }
        for (name in listOf("hypertension_grade_1", "hypertension_grade_2", "hypertension_grade_3")) {
            assertNotNull(cards.getValue(name).chipLabel)
            assertEquals(HLBadge.Tone.warning, cards.getValue(name).chipTone)
        }
    }

    @Test
    fun `the mean is always one of the server, and the digest comes first`() {
        val strain = build(MetricKind.dayStrain, line = listOf(14.0, 11.0, 15.0), server = 12.0)
        assertEquals("12", strain.headlineValue)
        assertTrue(strain.showsSparkline)
        assertEquals("11", build(MetricKind.dayStrain, average("DAY_STRAIN" to 11.0), server = 13.0).headlineValue)
        assertFalse("nothing in 30 days", build(MetricKind.hrv, digest(""""summaries":{"HEART_RATE_VARIABILITY":{"avg30":null}}"""), line = listOf(45.0, 47.0)).hasAnyContent)
    }

    @Test
    fun `two columns only where both have something`() {
        assertEquals(listOf(true, false, false, false), listOf(true to true, false to true, true to false, false to false).map { (a, b) -> InsightsMetricColumns.columns(a, b) != InsightsMetricColumns.columns(false, false) })
    }
}
