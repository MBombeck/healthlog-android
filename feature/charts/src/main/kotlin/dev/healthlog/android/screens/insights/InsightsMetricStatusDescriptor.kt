package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.BPClassification
import dev.healthlog.android.models.BPTargets
import dev.healthlog.android.models.ComprehensiveDigest
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.util.localized

/** What the status card says, worked out without a view. Every part is there only when the server said something. */
object InsightsMetricStatusDescriptor {
    /** The blood pressure page only; the cards of the other metrics come with their pages. */
    fun build(kind: MetricKind, digest: ComprehensiveDigest?): InsightsMetricStatusCard.Descriptor? =
        if (kind == MetricKind.bloodPressure) buildBloodPressure(kind, digest) else null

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

    // inlined: bmiTargetType: ChartDetailStore+ServerBMI.kt, which reads the row in :data
    // omitted: sleepAverage, t_bmi_c164, buildBMI, bmiLabel, bmiTone, bmiBandHint, buildGeneric: the cards of the other metrics, with their pages
    // omitted: classificationChip, classificationTone, pctInTarget, headlineText, targetBandCaption, fmt: see above
}
