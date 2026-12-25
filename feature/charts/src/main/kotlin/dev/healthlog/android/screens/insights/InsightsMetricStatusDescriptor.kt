package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.label
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.BMIClassification
import dev.healthlog.android.models.BPClassification
import dev.healthlog.android.models.BPTargets
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.InsightsTargetsResponseDTO
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.MetricValueFormatter
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.availabilitySummaryKey
import dev.healthlog.android.models.detailFractionDigits
import dev.healthlog.android.models.displayName
import dev.healthlog.android.models.shortDisplayName
import dev.healthlog.android.models.shortTitle
import dev.healthlog.android.models.transform
import dev.healthlog.android.models.unitLabel
import dev.healthlog.android.repositories.average30
import dev.healthlog.android.screens.charts.MetricChartMath
import dev.healthlog.android.screens.charts.MetricDurationFormat
import dev.healthlog.android.screens.dashboard.displayName
import dev.healthlog.android.screens.insights.sub.InsightsTargetStatusLabel
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.bmiTargetType
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** What the status card says, worked out without a view. Every part is there only when the server said something. */
object InsightsMetricStatusDescriptor {
    fun build(
        kind: MetricKind,
        digest: ComprehensiveDigest?,
        target: InsightsTargetsResponseDTO.TargetItem? = null,
        sparklineValues: List<Double>? = null,
        units: UnitPreferences = UnitPreferences.standard,
        serverAverage30: Double? = null,
        nights30: List<Double>? = null,
    ): InsightsMetricStatusCard.Descriptor = when (kind) {
        MetricKind.bloodPressure -> buildBloodPressure(kind, digest)
        MetricKind.bmi -> buildBMI(kind, digest, target?.takeIf { it.type == bmiTargetType }, sparklineValues)
        // Only the row whose range is about the values of this page.
        else -> buildGeneric(kind, digest, target?.takeIf { it.type == MetricChartMath.bandTargetType(kind) }, serverAverage30, nights30, sparklineValues, units)
    }

    /**
     * The mean of the nights in hours. The one of the server counts while it
     * lies between the shortest and the longest night, else the nights speak:
     * an older server averaged the stages of a night.
     */
    fun sleepAverage(server: Double?, nights: List<Double>?): Double? {
        val hours = nights.orEmpty().filter { it.isFinite() && it > 0 }
        if (hours.isEmpty()) return server?.takeIf { it.isFinite() && it in 0.0..24.0 }
        // The series carries hours to two places.
        val slack = 0.01
        return server?.takeIf { it.isFinite() && it >= hours.min() - slack && it <= hours.max() + slack } ?: hours.average()
    }

    /** The class and the mean of the server. Its range is no own target, so there is neither a share nor a bar. */
    private fun buildBMI(kind: MetricKind, digest: ComprehensiveDigest?, target: InsightsTargetsResponseDTO.TargetItem?, sparklineValues: List<Double>?): InsightsMetricStatusCard.Descriptor {
        val classification = if (target != null) target.classification?.let { BMIClassification.normalise(it.category) } else digest?.bmiClassification
        return InsightsMetricStatusCard.Descriptor(
            title = kind.displayName,
            guidelineCaption = localized("insights.digest.bmi.guideline.who2000"),
            sourcesTopic = MedicalSourceTopic.Bmi,
            chipLabel = classification?.let { bmiLabel(it) },
            chipTone = when (classification) {
                BMIClassification.normal -> HLBadge.Tone.success
                BMIClassification.unknown, null -> HLBadge.Tone.neutral
                else -> HLBadge.Tone.warning
            },
            chipCaption = localized("insights.metric.statusCard.notADiagnosis"),
            headlineValue = target?.average30?.takeIf { it.isFinite() }?.let { HLValueFormat.number(it, fractionDigits = 1..1) },
            unitCaption = kind.unit,
            pctInTarget = null,
            targetBandCaption = classification?.let { bmiBandHint(it) },
            sparklineValues = sparklineValues,
            identifierSuffix = kind.rawValue,
        )
    }

    private fun bmiLabel(c: BMIClassification): String = when (c) {
        BMIClassification.underweight -> localized("Underweight")
        BMIClassification.normal -> localized("Normal weight")
        BMIClassification.overweight -> localized("Overweight")
        BMIClassification.obeseGradeI -> localized("Obesity class I")
        BMIClassification.obeseGradeII -> localized("Obesity class II")
        BMIClassification.obeseGradeIII -> localized("Obesity class III")
        BMIClassification.unknown -> localized("Unknown")
    }

    private fun bmiBandHint(c: BMIClassification): String = when (c) {
        BMIClassification.underweight -> localized("WHO < 18.5")
        BMIClassification.normal -> localized("WHO 18.5 – 24.9")
        BMIClassification.overweight -> localized("WHO 25.0 – 29.9")
        BMIClassification.obeseGradeI -> localized("WHO 30.0 – 34.9")
        BMIClassification.obeseGradeII -> localized("WHO 35.0 – 39.9")
        BMIClassification.obeseGradeIII -> localized("WHO ≥ 40.0")
        BMIClassification.unknown -> localized("Classification unavailable")
    }

    /** The mean is the one of the server and nothing else, the class and the range come from its targets. */
    private fun buildGeneric(
        kind: MetricKind, digest: ComprehensiveDigest?, target: InsightsTargetsResponseDTO.TargetItem?, serverAverage30: Double?, nights30: List<Double>?,
        sparklineValues: List<Double>?, units: UnitPreferences,
    ): InsightsMetricStatusCard.Descriptor {
        val server30 = kind.availabilitySummaryKey?.let { digest?.summaries?.get(it)?.avg30 } ?: serverAverage30
        val average = if (kind == MetricKind.sleep) sleepAverage(server30, nights30) else server30
        val headline = average?.let { MetricDurationFormat.text(it, kind) ?: headlineText(kind, it, units) }
        val chip = classificationChip(target)
        val pct = pctInTarget(target)
        val band = targetBandCaption(target, units)
        return InsightsMetricStatusCard.Descriptor(
            title = kind.displayName,
            shortTitle = kind.shortDisplayName,
            guidelineCaption = null,
            chipLabel = chip?.first,
            chipTone = chip?.second ?: HLBadge.Tone.neutral,
            headlineValue = headline,
            unitCaption = MetricDurationFormat.unit(units.unitLabel(kind), kind),
            pctInTarget = pct,
            inTargetWindowLabel = if (pct != null) localized("30d") else null,
            targetBandCaption = band,
            // Without a range the course says how the month went.
            sparklineValues = sparklineValues.takeIf { pct == null && band == null && headline != null },
            identifierSuffix = kind.rawValue,
        )
    }

    fun classificationChip(from: InsightsTargetsResponseDTO.TargetItem?): Pair<String, HLBadge.Tone>? {
        val classification = from?.classification?.takeIf { it.category.isNotEmpty() } ?: return null
        return InsightsTargetStatusLabel.label(classification.category) to classificationTone(classification.color)
    }

    /** The colour the server gives a class. No value of a person is drawn as an alarm. */
    fun classificationTone(color: String): HLBadge.Tone = when (color) {
        "var(--success)" -> HLBadge.Tone.success
        "var(--warning)", "var(--dracula-yellow)", "var(--chart-3)", "var(--destructive)" -> HLBadge.Tone.warning
        else -> HLBadge.Tone.neutral
    }

    private fun pctInTarget(from: InsightsTargetsResponseDTO.TargetItem?): Int? {
        if (from?.range == null || from.insufficientData || from.daysLogged30d <= 0) return null
        return (from.daysInRange30d.toDouble() / from.daysLogged30d * 100).rounded().toInt()
    }

    private fun headlineText(kind: MetricKind, average: Double, units: UnitPreferences): String {
        val identity = { value: Double -> HLValueFormat.number(value, fractionDigits = kind.detailFractionDigits) }
        return if (units.transform(kind).rescales) MetricValueFormatter.account(average, kind, units, identity = identity) else identity(average)
    }

    private fun targetBandCaption(from: InsightsTargetsResponseDTO.TargetItem?, units: UnitPreferences): String? {
        val range = from?.range ?: return null
        val display = TargetUnitDisplay(type = from.type, serverUnit = from.unit, units = units)
        fun bound(value: Double) = display.value(value).let { HLValueFormat.number(it, fractionDigits = if (it == it.rounded()) 0..0 else 1..1) }
        val low = bound(range.min)
        val high = bound(range.max)
        return if (display.unit.isEmpty()) localized("Target: %@–%@", low, high) else localized("Target: %@–%@ %@", low, high, display.unit)
    }

    private fun buildBloodPressure(kind: MetricKind, digest: ComprehensiveDigest?): InsightsMetricStatusCard.Descriptor {
        val sys = digest?.summaries?.get("BLOOD_PRESSURE_SYS")?.avg30
        val dia = digest?.summaries?.get("BLOOD_PRESSURE_DIA")?.avg30
        fun whole(value: Double) = HLValueFormat.number(value, fractionDigits = 0..0)
        val classification = digest?.bpClassification
        return InsightsMetricStatusCard.Descriptor(
            title = kind.displayName,
            guidelineCaption = localized("insights.digest.bp.guideline.esh2023"),
            sourcesTopic = MedicalSourceTopic.BloodPressureClassification,
            chipLabel = classification?.let { bpLabel(it) },
            chipTone = classification?.let { bpTone(it) } ?: HLBadge.Tone.neutral,
            // The name of a category is no diagnosis, and the card says so beside it.
            chipCaption = localized("insights.metric.statusCard.notADiagnosis"),
            headlineValue = if (sys != null && dia != null) "${whole(sys)}/${whole(dia)}" else null,
            unitCaption = kind.unit,
            pctInTarget = digest?.bpPctInTarget,
            // The server measures it over 90 days, not over the 30 of the average.
            inTargetWindowLabel = if (digest?.bpPctInTarget != null) localized("90d") else null,
            targetBandCaption = digest?.bpTargets?.let { bpTargetBandCaption(it) },
            identifierSuffix = kind.rawValue,
        )
    }

    private fun bpLabel(c: BPClassification): String = when (c) {
        BPClassification.optimal -> localized("insights.digest.bp.optimal")
        BPClassification.normal -> localized("insights.digest.bp.normal")
        BPClassification.highNormal -> localized("High-normal")
        BPClassification.hypertensionGrade1 -> localized("Hypertension grade 1")
        BPClassification.hypertensionGrade2 -> localized("Hypertension grade 2")
        BPClassification.hypertensionGrade3 -> localized("Hypertension grade 3")
        BPClassification.unknown -> localized("Unknown")
    }

    /** No category of readings at home is drawn as an alarm. */
    private fun bpTone(c: BPClassification): HLBadge.Tone = when (c) {
        BPClassification.optimal, BPClassification.normal -> HLBadge.Tone.success
        BPClassification.highNormal -> HLBadge.Tone.info
        BPClassification.hypertensionGrade1, BPClassification.hypertensionGrade2, BPClassification.hypertensionGrade3 -> HLBadge.Tone.warning
        BPClassification.unknown -> HLBadge.Tone.neutral
    }

    /** Only the band the server sent. A missing edge is never filled in. */
    fun bpTargetBandCaption(t: BPTargets): String? {
        fun mmHg(value: Double) = HLValueFormat.number(value, fractionDigits = 0..1)
        return localized(
            "insights.digest.bp.targetBand.text %@ %@ %@ %@",
            mmHg(t.sysLow ?: return null), mmHg(t.sysHigh ?: return null), mmHg(t.diaLow ?: return null), mmHg(t.diaHigh ?: return null),
        )
    }

    // inlined: bmiTone, fmt: buildBMI and targetBandCaption
    // inlined: bmiTargetType: ChartDetailStore+ServerBMI.kt, which reads the row in :data
}

// inlined: t_bmi_c164: the title of MetricKind.bmi
