package dev.healthlog.android.screens.measure

import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.util.fromRawValue
import java.util.Locale

/** Pain from 0 to 10, in whole steps. The server takes any number between them, so the form has to. */
internal object PainScoreInput {
    val range = 0..10

    fun clamp(value: Int): Int = value.coerceIn(range)

    fun isValid(value: Int): Boolean = value in range
}

/** The kinds logged last on this phone, the newest first, as one line of text. */
internal object MeasureRecentKinds {
    /** What this app does not know or the form does not offer drops out. */
    fun parse(raw: String, allowed: List<MetricKind>): List<MetricKind> = raw.split(",").mapNotNull { MetricKind.entries.fromRawValue(it) }.filter { it in allowed }

    fun push(picked: MetricKind, into: String, allowed: List<MetricKind>, limit: Int): String =
        (listOf(picked) + parse(into, allowed).filter { it != picked }).take(limit).joinToString(",") { it.rawValue }
}

/** The example in an empty field, as the language writes numbers. In the units of the server; the form converts it. */
internal object MeasurePlaceholder {
    data class Example(val value: Double, val fractionDigits: Int)

    val examples: Map<MetricKind, Example> = mapOf(
        MetricKind.weight to Example(72.4, 1), MetricKind.glucose to Example(92.0, 0), MetricKind.pulse to Example(62.0, 0), MetricKind.bodyFat to Example(22.5, 1),
        MetricKind.bodyTemperature to Example(36.8, 1), MetricKind.spo2 to Example(98.0, 0), MetricKind.bodyWater to Example(42.0, 0), MetricKind.boneMass to Example(3.2, 1),
        MetricKind.restingHeartRate to Example(55.0, 0), MetricKind.hrv to Example(45.0, 0), MetricKind.vo2Max to Example(42.5, 1),
        MetricKind.gripStrength to Example(38.0, 1), MetricKind.waistCircumference to Example(84.0, 1),
    )

    fun text(kind: MetricKind, locale: Locale = Locale.getDefault()): String {
        val example = examples[kind] ?: Example(0.0, 0)
        return HLValueFormat.number(example.value, fractionDigits = example.fractionDigits..example.fractionDigits, grouping = false, locale = locale)
    }
}
