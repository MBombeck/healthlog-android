package dev.healthlog.android.models

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog
import dev.healthlog.android.pharmacokinetics.Glp1PK
import dev.healthlog.android.util.LocaleDecimalParser
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.rounded
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Test

/** What is measured and written down, against the iOS code. */
class BodyDataVectorTest {
    private fun language(name: String): Locale = Locale.forLanguageTag(name.replace('_', '-'))

    @Test
    fun `a number as it is typed`() = compare("bodydata", "typed", "language", "text") { row ->
        mapOf("value" to LocaleDecimalParser.parse(row.text("text"), locale = language(row.text("language"))))
    }

    @Test
    fun `a number as it was recorded`() = compare("bodydata", "recorded", "language") { row ->
        mapOf("text" to RecordedNumber.text(row.number("value"), printed = row.numberOrNull("printed"), locale = language(row.text("language"))))
    }

    @Test
    fun `an amount of a nutrient`() = compare("bodydata", "amounts", "language") { row ->
        mapOf("text" to NutrientDisplay.formatted(row.number("amount"), wireUnit = row.text("unit"), locale = language(row.text("language"))))
    }

    @Test
    fun `the level of a medication`() {
        val start = Instant.parse("2026-12-01T08:00:00Z")
        val now = start.addingTimeInterval(20.0 * 86_400)
        val doses = (0 until 4).map { Glp1PK.DoseEvent(takenAt = start.addingTimeInterval(it * 7.0 * 86_400), doseMg = 2.5 + it * 2.5) }
        val options = Glp1PK.Options(windowHoursBefore = 21.0 * 24, windowHoursAfter = 24.0, stepHours = 12.0)
        val curves = GLP1DrugCatalog.allDrugIDs.associateWith { drug ->
            Glp1PK.curve(drug, doses, asOf = now, options = options).associateBy { it.tHours }
        }
        compare("bodydata", "levels") { row ->
            val drug = checkNotNull(GLP1DrugCatalog.allDrugIDs.fromRawValue(row.text("drug")))
            val hours = row.number("tHours")
            mapOf(
                "level" to curves.getValue(drug)[hours]?.let { (it.concentration * 1e9).rounded() / 1e9 },
                "phase" to Glp1PK.shotPhase(drug, doses, asOf = now.addingTimeInterval(hours * 3600)).rawValue,
            )
        }
    }

    @Test
    fun `a medication by its name`() = compare("bodydata", "brands") { row ->
        mapOf("drug" to GLP1DrugCatalog.detectDrugID(fromMedicationName = row.text("name"))?.rawValue)
    }

    @Test
    fun `a target in the unit of the account`() = compare("bodydata", "targets") { row ->
        val units = if (row.text("account") == "metric") {
            UnitPreferences.standard
        } else {
            UnitPreferences(
                weight = WeightUnit.lb, bloodPressure = BloodPressureUnit.kPa, glucose = GlucoseUnit.mmolL, system = HLUnitPreference.imperial,
            )
        }
        val metric = checkNotNull(ThresholdMetric.entries.fromRawValue(row.text("metric")))
        val adapter = metric.unitAdapter(units)
        val bounds = adapter.bounds(metric.bounds)
        mapOf(
            "unit" to adapter.unit, "min" to bounds.start, "max" to bounds.endInclusive, "display" to adapter.toDisplay(68.04),
            "canonical" to adapter.toCanonical(7.35),
        )
    }

    @Test
    fun `what can be entered by hand`() = compare("bodydata", "ranges") { row ->
        val range = MeasurementRanges.range(`for` = checkNotNull(MetricKind.entries.fromRawValue(row.text("kind"))))
        mapOf("lower" to range?.start, "upper" to range?.endInclusive)
    }

    @Test
    fun `the track of a workout`() = compare("bodydata", "tracks") { row ->
        val count = row.numberOrNull("count")?.toInt()
        if (count != null) return@compare mapOf("kept" to WorkoutRouteWire.thinIndices(count = count, max = row.int("max")))
        val start = Instant.parse("2026-12-01T08:00:00Z")
        val speeds = listOf(2.837, -1.0, 51.0, Double.NaN, 0.0)
        val fixes = (0 until 5).map { index ->
            WorkoutRouteLocation(
                latitude = 51.48181234 + index * 0.0001234567,
                longitude = 7.21623456 - index * 0.0001,
                altitude = if (index == 3) null else 96.44,
                timestamp = start.addingTimeInterval((4 - index) * 5.0),
                speed = speeds[index],
            )
        }
        val nowhere = WorkoutRouteLocation(latitude = 91.0, longitude = 0.0, altitude = null, timestamp = start, speed = null)
        val result = WorkoutRouteWire.route(from = fixes + nowhere)
        mapOf("usable" to result.usableCount, "track" to hlJson.encodeToJsonElement(checkNotNull(result.route)))
    }
}
