package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.screens.insights.sub.SameTimeBaselineBlock
import dev.healthlog.android.util.localized

/** What the (i) of a metric page explains: the metric, a section for each card with a method of its own, and the references. */
object InsightsMetricInfo {
    /** [sleepDebtDevice]: the device whose own sleep debt the page of the sleep shows; the computed one is explained only without it. */
    fun content(`for`: MetricKind, showsCorrelation: Boolean, sleepDebtDevice: String? = null): HLInfoContent = HLInfoContent(
        title = `for`.displayName,
        identifier = "insights.metric.info.sheet.${`for`.rawValue}",
        about = about(`for`),
        topic = MedicalSourceTopic.Metric(`for`).takeIf { HLSourcesLink.isRenderable(it) },
        sections = sections(`for`, showsCorrelation, sleepDebtDevice),
        // A way of measuring the variability: it reads that guide.
        learnMoreConcept = if (`for` == MetricKind.hrvRMSSD) MetricKind.hrv.rawValue else `for`.rawValue,
    )

    /** Null when there is no text. The sheet never makes one up. */
    fun about(`for`: MetricKind): String? {
        InsightsExplainer.resolve(`for`)?.let { return it.body }
        val key = "insights.metric.${`for`.rawValue}.description"
        return localized(key).takeIf { it != key && it.isNotEmpty() }
    }

    private fun sections(`for`: MetricKind, showsCorrelation: Boolean, sleepDebtDevice: String?): List<HLInfoContent.Section> = listOfNotNull(
        // The method says what both are and how they are derived, once.
        HLInfoContent.Section.method(MedicalSourceTopic.PulsePressureMAP).takeIf { `for` == MetricKind.bloodPressure },
        HLInfoContent.Section.method(MedicalSourceTopic.BloodPressureClassification).takeIf { `for` == MetricKind.bloodPressure },
        HLInfoContent.Section.method(MedicalSourceTopic.Bmi).takeIf { `for` == MetricKind.bmi },
        if (`for` == MetricKind.pulse) {
            HLInfoContent.Section.method(MedicalSourceTopic.HealthStatus, title = localized("insights.intraday.title"), lead = localized("insights.intraday.caption"))
        } else {
            null
        },
        HLInfoContent.Section(localized("sleep.debt.title"), listOf(localized("sleep.debt.computedInfo"))).takeIf { `for` == MetricKind.sleep && sleepDebtDevice == null },
        HLInfoContent.Section(localized("sleep.chronotype.title"), listOf(localized("sleep.chronotype.info"))).takeIf { `for` == MetricKind.sleep },
        if (`for` == MetricKind.sleep) HLInfoContent.Section.method(MedicalSourceTopic.SleepRhythm, title = localized("sources.sheet.methodTitle")) else null,
        HLInfoContent.Section(localized("insights.sameTimeBaseline.title"), listOf(localized("insights.sameTimeBaseline.info.dailyTotal")))
            .takeIf { SameTimeBaselineBlock.supportedType(`for`) != null },
        HLInfoContent.Section.method(MedicalSourceTopic.Correlations).takeIf { showsCorrelation },
    )
}
