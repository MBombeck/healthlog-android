package dev.healthlog.android.screens.insights

import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.displayName
import dev.healthlog.android.util.localized

/** What the (i) of a metric page explains: the metric, a section for each card with a method of its own, and the references. */
object InsightsMetricInfo {
    fun content(`for`: MetricKind, showsCorrelation: Boolean): HLInfoContent = HLInfoContent(
        title = `for`.displayName,
        identifier = "insights.metric.info.sheet.${`for`.rawValue}",
        about = about(`for`),
        topic = MedicalSourceTopic.Metric(`for`).takeIf { HLSourcesLink.isRenderable(it) },
        sections = sections(`for`, showsCorrelation),
        // A way of measuring the variability: it reads that guide.
        learnMoreConcept = if (`for` == MetricKind.hrvRMSSD) MetricKind.hrv.rawValue else `for`.rawValue,
    )

    /** Null when there is no text. The sheet never makes one up. */
    fun about(`for`: MetricKind): String? {
        InsightsExplainer.resolve(`for`)?.let { return it.body }
        val key = "insights.metric.${`for`.rawValue}.description"
        return localized(key).takeIf { it != key && it.isNotEmpty() }
    }

    private fun sections(`for`: MetricKind, showsCorrelation: Boolean): List<HLInfoContent.Section> = listOfNotNull(
        // The method says what both are and how they are derived, once.
        HLInfoContent.Section.method(MedicalSourceTopic.PulsePressureMAP).takeIf { `for` == MetricKind.bloodPressure },
        HLInfoContent.Section.method(MedicalSourceTopic.BloodPressureClassification).takeIf { `for` == MetricKind.bloodPressure },
        HLInfoContent.Section.method(MedicalSourceTopic.Bmi).takeIf { `for` == MetricKind.bmi },
        // The day curve of the pulse, the sleep debt and rhythm and the same-time comparison are explained once their cards are here.
        HLInfoContent.Section.method(MedicalSourceTopic.Correlations).takeIf { showsCorrelation },
    )
}

// omitted: insights_intraday_title, insights_intraday_caption: the day curve of the pulse, with its page
// omitted: sleep_debt_title, sleep_debt_computedinfo, sleep_chronotype_title, sleep_chronotype_info, sources_sheet_methodtitle: with the sleep page
// omitted: insights_sametimebaseline_title, insights_sametimebaseline_info_dailytotal: with the pages of the daily sums
