package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.DerivedMetricDTO
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.screens.insights.sub.ScoreDetailModel
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who worked a score out: the server says it, and nothing is guessed beside its word. */
class ScoreOriginContractTests : RuleTest() {
    private val scores = listOf("RECOVERY_SCORE", "STRESS_SCORE", "STRAIN_SCORE")
    private val estimate get() = localized("insights.scores.origin.estimate")
    private val device get() = localized("insights.scores.origin.device")

    private fun wire(metric: String, value: String = "", inputs: String = ""): DerivedMetricDTO {
        val plain = score(metric, 61.0, band = "yellow", value = value)
        return plain.copy(provenance = plain.provenance.copy(inputs = inputs.split(",").filter { it.isNotEmpty() }))
    }

    private fun origin(dto: DerivedMetricDTO, contract: Boolean = true) = WellnessScorePresentation.origin(dto, contract)

    private fun page(dto: DerivedMetricDTO, contract: Boolean = true) = ScoreDetailModel.derived(dto, assessment = null, contract = contract)

    @Test
    fun `an origin labels every score the same way, with the key and without it`() {
        for (metric in scores) for (contract in listOf(true, false)) {
            assertEquals(estimate, origin(wire(metric, """"origin":"estimate","deviceSource":null"""), contract).label)
            assertEquals(device, origin(wire(metric, """"origin":"device","deviceSource":"WHOOP""""), contract).label)
            assertNull(origin(wire(metric, """"origin":"computed","deviceSource":null"""), contract).label)
            assertEquals(ScoreOrigin.estimate, page(wire(metric, """"origin":"estimate""""), contract).origin)
        }
    }

    @Test
    fun `beside an origin nothing is read out of the inputs or the value of a device`() {
        for (contract in listOf(true, false)) {
            assertEquals(ScoreSource(ScoreOrigin.healthLog), WellnessScorePresentation.source(wire("RECOVERY_SCORE", """"origin":"computed"""", inputs = "WHOOP_RECOVERY"), contract))
            assertEquals(ScoreOrigin.estimate, origin(wire("STRAIN_SCORE", """"origin":"estimate","device":{"value":12.4,"scaleMax":21}"""), contract))
            assertEquals(ScoreSource(ScoreOrigin.device, MeasurementSource.garmin), WellnessScorePresentation.source(wire("STRESS_SCORE", """"origin":"device","deviceSource":"GARMIN""""), contract))
        }
    }

    @Test
    fun `a server with the key that names no origin gets no label`() {
        for (metric in scores) {
            val page = page(wire(metric))
            assertNull(page.origin.label)
            assertFalse(localized("insights.scores.estimateNoFactors") in page.breakdownNote || localized("insights.scores.deviceNoFactors") in page.breakdownNote)
            assertNull(origin(wire(metric, """"device":{"value":12.4,"scaleMax":21}""", inputs = "WHOOP_RECOVERY")).label)
        }
    }

    @Test
    fun `an unknown or broken origin costs no score and shows no label`() {
        for (value in listOf(""""origin":"blended","deviceSource":"WHOOP"""", """"origin":7,"deviceSource":{"id":"WHOOP"}""")) {
            val dto = wire("STRESS_SCORE", value)
            assertEquals(61.0, dto.value?.score)
            assertNull(origin(dto).label)
        }
        for (value in listOf(""""origin":"device","deviceSource":"FUTURE_RING"""", """"origin":"device","deviceSource":null""")) {
            assertEquals(ScoreSource(ScoreOrigin.device), WellnessScorePresentation.source(wire("RECOVERY_SCORE", value), contract = true))
        }
        assertEquals("other scores read none", ScoreOrigin.healthLog, origin(wire("READINESS", """"origin":"device","deviceSource":"WHOOP"""")))
    }

    @Test
    fun `origin and device outlive the store`() {
        for (dto in listOf(wire("RECOVERY_SCORE", """"origin":"device","deviceSource":"POLAR""""), wire("STRESS_SCORE"))) {
            assertEquals(dto, hlJson.decodeFromString<DerivedMetricDTO>(hlJson.encodeToString(dto)))
        }
    }

    /** Whoever measured is named, and nobody else. */
    @Test
    fun `the recovery of a device carries the name of its maker`() {
        val makers = mapOf("WHOOP" to "WHOOP", "OURA" to "Oura", "POLAR" to "Polar")
        for ((wire, maker) in makers) {
            val page = page(wire("RECOVERY_SCORE", """"origin":"device","deviceSource":"$wire""""))
            assertEquals(listOf(localized("insights.scores.deviceNoFactors")), page.breakdownNote)
            for (text in listOf(page.whatIs, page.caveat, page.footnotes.first())) {
                assertTrue("$wire: $text", maker in text.orEmpty())
                assertTrue("$wire: $text", makers.values.none { it != maker && it in text.orEmpty() })
            }
        }
        for (source in listOf("\"GARMIN\"", "null")) {
            val page = page(wire("RECOVERY_SCORE", """"origin":"device","deviceSource":$source"""))
            assertEquals(ScoreOrigin.device, page.origin)
            assertFalse("WHOOP" in "${page.whatIs} ${page.caveat} ${page.footnotes}")
        }
    }

    @Test
    fun `a server before the key labels as it did`() {
        assertEquals(estimate, origin(wire("STRESS_SCORE", inputs = "STRESS_SCORE"), contract = false).label)
        assertEquals(estimate, origin(wire("STRAIN_SCORE", inputs = "STRAIN_SCORE"), contract = false).label)
        assertEquals(device, origin(wire("STRAIN_SCORE", """"device":{"value":18.1,"scaleMax":21}""", inputs = "DAY_STRAIN"), contract = false).label)
        assertNull(origin(wire("RECOVERY_SCORE", inputs = "RECOVERY_SCORE"), contract = false).label)
        assertEquals(ScoreSource(ScoreOrigin.device, MeasurementSource.whoop), WellnessScorePresentation.source(wire("RECOVERY_SCORE", inputs = "WHOOP_RECOVERY"), contract = false))
        val recovery = page(wire("RECOVERY_SCORE", inputs = "RECOVERY_SCORE"), contract = false)
        assertEquals(listOf(localized("insights.recovery.method")), recovery.breakdownNote)
        assertTrue("${recovery.footnotes}", recovery.footnotes.first().endsWith(localized("insights.provenance.recovery.hrv")))
    }

    @Test
    fun `the key is remembered from the answer of the version`() {
        val defaults = InMemoryUserDefaults()
        assertEquals("insights.score-origin", ServerFeatureKey.scoreOrigin.rawValue)
        assertFalse(ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin, defaults))
        ServerFeatureKeys.record(listOf("insights.score-origin", "daily.morning"), defaults)
        assertTrue(ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin, defaults))
        ServerFeatureKeys.record(listOf("daily.morning"), defaults)
        assertFalse(ServerFeatureKeys.isOpen(ServerFeatureKey.scoreOrigin, defaults))
    }
}
