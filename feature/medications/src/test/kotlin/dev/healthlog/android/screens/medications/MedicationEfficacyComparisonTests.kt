package dev.healthlog.android.screens.medications

import dev.healthlog.android.models.MedicationEfficacyDTO
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which words stand under the comparison, from `EfficacyResultContractTests` of iOS: what is read there is tested in :core. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MedicationEfficacyComparisonTests {
    @get:Rule
    val words = AppWords()

    private val sentence = "Since the start the average is 8 mmHg lower."
    private val means = """{"present":true,"reason":null,"before":{"mean":139,"count":6,"from":"2026-01-19T08:00:00Z","to":"2026-02-23T08:00:00Z"},
        "after":{"mean":131,"count":8,"from":"2026-03-02T08:00:00Z","to":"2026-04-20T08:00:00Z"},"delta":{"mean":-8,"pct":-5.8}}"""

    private fun short(reason: String) = """{"present":false,"reason":"$reason"}"""
    private fun result(direction: String?) = """{"direction":${direction?.let { "\"$it\"" }},"text":"$sentence"}"""
    private fun shown(beforeAfter: String, result: String?, offered: Boolean) = MedicationEfficacyComparison.of(
        hlJson.decodeFromString<MedicationEfficacyDTO.Target>(
            """{"kind":"metric","key":"BLOOD_PRESSURE_SYS","label":"Systolic","unit":"mmHg","primary":true,"referenceBand":null,"series":[],
            "beforeAfter":$beforeAfter,"levelShift":null,"segmented":null,"result":$result}""",
        ),
        minWeeksPerSide = 2, resultOffered = offered,
    )

    @Test
    fun `with the key the sentence of the server stands as it comes, with both means`() {
        for (direction in MedicationEfficacyComparison.Direction.entries) {
            val shown = shown(means, result(direction.name), offered = true)
            assertEquals(sentence to direction, shown.sentence to shown.direction)
            assertEquals(MedicationEfficacyComparison.Means("139 mmHg", "131 mmHg"), shown.means)
            assertEquals(localized("med.wirkung.beforeAfter.counts", 6, 8), shown.counts)
        }
        val later = shown(means, result("sideways"), offered = true)
        assertTrue(later.sentence == sentence && later.direction == null)
    }

    @Test
    fun `with the key the app never says a sentence of its own`() {
        val short = shown(short("insufficient_before"), result(null), offered = true)
        assertTrue(short.sentence == sentence && short.isServerWorded && !short.isComparison && short.means == null && short.counts == null)
        for (one in listOf(shown(means, null, true), shown(short("no_start"), """{"direction":null,"text":null}""", true), shown(short("no_data"), "\"broken\"", true))) {
            assertNull(one.sentence)
        }
    }

    @Test
    fun `without the key it reads as before, also when a result came`() {
        for (result in listOf(result("lower"), null)) {
            val shown = shown(means, result, offered = false)
            assertEquals(localized("med.wirkung.beforeAfter.summary", "139 mmHg", "131 mmHg", MedicationEfficacyComparison.format(-8.0, "mmHg")), shown.sentence)
            assertFalse(shown.isServerWorded)
            assertTrue(shown.direction == null && shown.means == null && shown.isComparison)
        }
        val reasons = mapOf(
            "insufficient_before" to localized("med.wirkung.beforeAfter.needBefore", 2), "insufficient_after" to localized("med.wirkung.beforeAfter.needAfter", 2),
            "no_data" to localized("med.wirkung.beforeAfter.needData", 2), "no_start" to localized("med.wirkung.beforeAfter.needStart"),
        )
        for ((reason, own) in reasons) assertEquals(own, shown(short(reason), result(null), offered = false).sentence)
    }
}
