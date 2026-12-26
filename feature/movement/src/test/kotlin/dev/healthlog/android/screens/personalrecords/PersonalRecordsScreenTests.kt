package dev.healthlog.android.screens.personalrecords

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.RecordBenchmark
import dev.healthlog.android.models.TimeBucket
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val achieved = Instant.parse("2026-11-14T08:00:00Z")

internal fun recordOf(
    type: String = "WEIGHT",
    value: Double = 72.0,
    unit: String = "kg",
    slot: String? = null,
    direction: PersonalRecordDTO.Direction = PersonalRecordDTO.Direction.max,
    externalId: String? = null,
    benchmark: RecordBenchmark? = null,
) = PersonalRecordDTO("pr-$type", "u1", type, slot, direction, value, unit, achieved, null, "MANUAL", externalId, achieved, benchmark)

internal fun enriched(base: PersonalRecordDTO, kind: MetricKind? = MetricKind.weight, previous: Double? = null, buckets: Set<TimeBucket> = TimeBucket.entries.toSet(), id: String = base.id) =
    PersonalRecord(id, base, kind, sparklineValues = emptyList(), peakIndex = null, previousValue = previous, buckets = buckets, impressiveness = 0.5)

/** The records of `EP2C2NutritionRecordsTests.swift`, `E2CMetricPagesTests.swift`, `F10bScreensPolishTests.swift`, `ServerVerdictsV143Tests.swift` and `Phase8CelebrationSemanticsTests.swift`. */
class PersonalRecordsScreenTests : RuleTest(Locale.GERMANY) {
    private val metric = UnitPreferences.standard

    // Which records stand where.

    @Test
    fun `a link chooses a window that shows its record, and keeps the chosen one if it does`() {
        assertEquals(TimeBucket.year, PersonalRecordsScreen.bucket(setOf(TimeBucket.year, TimeBucket.allTime), current = TimeBucket.month))
        assertEquals(TimeBucket.allTime, PersonalRecordsScreen.bucket(setOf(TimeBucket.year, TimeBucket.allTime), current = TimeBucket.allTime))
    }

    @Test
    fun `the streaks are not in the grid, and only a window with a record can be chosen`() {
        val streak = enriched(recordOf("ACTIVITY_STEPS", slot = "Serie über 10.000", externalId = "streak:2026-11-03..2026-11-14"), MetricKind.steps, id = "steps.streak")
        val old = enriched(recordOf(), buckets = setOf(TimeBucket.allTime))
        assertEquals(listOf(old), PersonalRecordsScreen.gridRecords(listOf(streak, old)))
        assertEquals(listOf(TimeBucket.allTime), PersonalRecordsScreen.availableBuckets(listOf(streak, old)))
    }

    @Test
    fun `two cards stand side by side until the text is very large`() {
        assertEquals(2, PersonalRecordsScreen.gridColumns(DynamicTypeSize.large))
        assertEquals(1, PersonalRecordsScreen.gridColumns(DynamicTypeSize.accessibility1))
    }

    @Test
    fun `one comparison for each measure`() {
        val norm = RecordBenchmark(35.0, 43.0, "ml/kg/min", "acsm", "ACSM")
        val first = enriched(recordOf("VO2_MAX", 41.0, "ml/kg/min", benchmark = norm), MetricKind.vo2Max, id = "a")
        val second = first.copy(id = "b")
        assertEquals(listOf("a"), PersonalRecordsScreen.comparisonPairs(listOf(first, second, enriched(recordOf())), metric).map { it.record.id })
    }

    // The card.

    @Test
    fun `a card opens its measure, and one without a page is shared`() {
        assertEquals(RecordCard.TapAction.OpenMetric(MetricKind.weight), RecordCard.tapAction(enriched(recordOf())))
        assertEquals(RecordCard.TapAction.Share, RecordCard.tapAction(enriched(recordOf(), kind = null)))
        assertEquals(RecordCard.TapAction.Share, RecordCard.tapAction(enriched(recordOf(), kind = MetricKind.unknown)))
    }

    @Test
    fun `the arrow says where it went, the colour whether that is better`() {
        fun style(absolute: Double, percent: Double?, direction: PersonalRecordDTO.Direction = PersonalRecordDTO.Direction.max) =
            RecordCard.deltaStyle(PersonalRecord.Delta(absolute, percent), direction).let { it.symbol to it.tone }
        val (max, min) = PersonalRecordDTO.Direction.max to PersonalRecordDTO.Direction.min
        assertEquals(null to HLBadge.Tone.neutral, style(0.1, 0.002))
        assertEquals("arrow.up" to HLBadge.Tone.success, style(5.0, 0.12))
        assertEquals("arrow.down" to HLBadge.Tone.warning, style(-5.0, null))
        assertEquals("arrow.down" to HLBadge.Tone.success, style(-3.0, -3.0 / 55, min))
        assertEquals("arrow.up" to HLBadge.Tone.warning, style(3.0, 3.0 / 52, min))
        assertEquals("arrow.up" to HLBadge.Tone.success, style(3.0, 3.0 / 52, max))
        assertEquals("arrow.up" to HLBadge.Tone.neutral, style(3.0, 3.0 / 52, PersonalRecordDTO.Direction.unknown))
    }

    @Test
    fun `a step of less than half a percent is said as it is`() {
        assertTrue("+12" in RecordCard.deltaLabel(PersonalRecord.Delta(5.0, 0.12)))
        assertEquals("+0,1", RecordCard.deltaLabel(PersonalRecord.Delta(0.1, 0.002)))
        assertEquals("+7", RecordCard.deltaLabel(PersonalRecord.Delta(7.0, null)))
    }

    @Test
    fun `a card is read with its name, value, day and change`() {
        val spoken = RecordCard.spoken(enriched(recordOf(value = 72.5), previous = 71.0), metric)
        assertTrue(spoken, "Gewicht" in spoken && "72,5 kg" in spoken && "14." in spoken)
        assertTrue(RecordCard.spoken(enriched(recordOf()), metric).endsWith(localized("records.a11y.newRecord")))
    }

    // The one at the top.

    @Test
    fun `the badge is without its note in brackets`() {
        assertEquals("Längste Serie", HeroRecordCard.badgeText("Längste Serie (Tage)"))
        assertEquals("Bester Tag", HeroRecordCard.badgeText(" Bester Tag "))
        for (slot in listOf(null, "", "  ")) assertNull(HeroRecordCard.badgeText(slot))
        assertEquals("(Tage)", HeroRecordCard.badgeText("(Tage)"))
    }

    @Test
    fun `a streak stands since its first day, any other record since its own`() {
        val first = LocalDate.of(2026, 11, 3).atStartOfDay(ZoneId.of("Europe/Berlin")).toLocalDate()
        val start = HeroRecordCard.sinceDate(recordOf(externalId = "streak:2026-11-03..2026-11-14"))
        assertEquals(first, start.atZone(ZoneId.of("Europe/Berlin")).toLocalDate())
        assertEquals(achieved, HeroRecordCard.sinceDate(recordOf()))
        assertNull(HeroRecordCard.streakStart("abc"))
    }

    // The band.

    private fun norm(type: String, value: Double, unit: String, benchmark: RecordBenchmark?, units: UnitPreferences = metric) =
        RecordBenchmarkBand(recordOf(type, value, unit, benchmark = benchmark), units)

    @Test
    fun `a record is compared where the server names a norm`() {
        val band = checkNotNull(norm("VO2_MAX", 41.0, "ml/kg/min", RecordBenchmark(35.0, 43.0, "ml/kg/min", "acsm", "ACSM")))
        assertEquals(listOf(35.0, 43.0, 41.0), listOf(band.low, band.high, band.value))
        assertEquals(RecordBenchmarkBand.Region.inside, band.region)
        assertEquals("ACSM", band.sourceLabel)
        assertEquals(localized("records.comparison.insideBand"), band.summary)
        assertNull(norm("ACTIVITY_STEPS", 18_000.0, "steps", null))
    }

    @Test
    fun `the band is in the unit of the record, or it is not drawn`() {
        val norm = RecordBenchmark(30.0, 45.0, "kg", "s", "l")
        val imperial = UnitPreferences.standard.copy(system = HLUnitPreference.imperial)
        val band = checkNotNull(norm("GRIP_STRENGTH", 40.0, "kg", norm, imperial))
        assertEquals(recordOf("GRIP_STRENGTH", 40.0).displayUnit(imperial), band.unit)
        assertEquals(recordOf("GRIP_STRENGTH", 40.0).displayValue(imperial), band.value, 1e-9)
        assertEquals(band.value * 30 / 40, band.low, 0.01)
        assertNull(norm("VO2_MAX", 41.0, "ml/kg/min", RecordBenchmark(5.0, 9.0, "mmol/L", "s", "l")))
    }

    @Test
    fun `the band and the value are both on the bar`() {
        for ((value, region) in listOf(10.0 to RecordBenchmarkBand.Region.below, 25.0 to RecordBenchmarkBand.Region.above, 15.0 to RecordBenchmarkBand.Region.inside)) {
            val band = RecordBenchmarkBand(low = 12.0, high = 20.0, value = value, unit = "", sourceLabel = "")
            assertEquals(region, band.region)
            for (point in listOf(12.0, 20.0, value)) assertTrue("$point", checkNotNull(band.position(point, 300.0)) in 0.0..300.0)
            assertNull(band.position(Double.NaN, 300.0))
        }
    }

    // The names.

    @Test
    fun `a measure has its short German name, and one nobody knows still has one`() {
        val names = mapOf(
            "WEIGHT" to "Gewicht", "hrv" to "HRV", "VO2_MAX" to "VO₂ max", "MOOD" to "Stimmung", "BODY_TEMPERATURE" to "Temperatur", "AUDIO_EXPOSURE_ENV" to "Lärm-Belastung",
        )
        for ((type, name) in names) assertEquals(name, MetricTypeLocalisation.label(type))
        assertTrue(MetricTypeLocalisation.label("UNKNOWN_METRIC").isNotEmpty())
        assertNotEquals("UNKNOWN_METRIC", MetricTypeLocalisation.label("UNKNOWN_METRIC"))
        for (type in MetricTypeLocalisation.knownTypes) assertFalse(type, "." in MetricTypeLocalisation.label(type))
    }

    // The celebration.

    @Test
    fun `the celebration says the measure and the value it shows`() {
        val record = recordOf(value = 78.2)
        val spoken = CelebrationOverlay.spokenAchievement(record)
        assertTrue(spoken, "Gewicht" in spoken && "78,2 kg" in spoken)
        assertTrue("12 x" in CelebrationOverlay.spokenAchievement(recordOf("SOMETHING_NEW", 12.0, "x")))
    }

    @Test
    fun `a whole number has no decimal, and no number is a dash`() {
        assertEquals("7", CelebrationOverlay.valueText(recordOf("SOMETHING_NEW", 7.0, "")))
        assertTrue(CelebrationOverlay.valueText(recordOf("ACTIVITY_STEPS", 23412.0, "Steps")).startsWith("23.412 "))
        for (value in listOf(Double.POSITIVE_INFINITY, Double.NaN)) assertEquals("—", CelebrationOverlay.valueText(recordOf(value = value)))
    }

    @Test
    fun `every piece of the confetti leaves the middle and ends within two seconds`() {
        val pieces = Particle.seed(60, listOf(Color.Black), Random(1))
        val size = Size(400f, 800f)
        assertEquals(60, pieces.size)
        for (piece in pieces) {
            assertEquals(Offset(200f, 400f), piece.position(0f, size))
            assertTrue(piece.velocity.y < 0 && piece.lifespan < 2f)
            assertTrue(piece.position(piece.lifespan, size).y > piece.position(0.05f, size).y)
        }
    }

    @Test
    fun `the source of a comparison is in the catalogue`() = assertNotNull(localized("benchmark.source.title").takeIf { it != "benchmark.source.title" })
}
