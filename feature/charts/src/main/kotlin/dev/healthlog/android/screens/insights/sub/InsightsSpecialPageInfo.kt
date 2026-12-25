package dev.healthlog.android.screens.insights.sub

import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.screens.insights.InsightsExplainer
import dev.healthlog.android.util.localized

/** What the (i) of the pages without a metric says. */
object InsightsSpecialPageInfo {
    fun mood(showsCorrelation: Boolean): HLInfoContent = HLInfoContent(
        title = localized("Mood"),
        identifier = "insights.mood.info.sheet",
        about = InsightsExplainer.copy(slug = "mood")?.body,
        topic = MedicalSourceTopic.Mood,
        sections = listOfNotNull(HLInfoContent.Section.method(MedicalSourceTopic.Correlations).takeIf { showsCorrelation }),
        learnMoreConcept = "MOOD",
    )

    fun medications(showsCorrelation: Boolean): HLInfoContent = HLInfoContent(
        title = localized("Medications"),
        identifier = "insights.medications.info.sheet",
        about = InsightsExplainer.copy(slug = "medications")?.body,
        sections = listOfNotNull(
            HLInfoContent.Section.method(MedicalSourceTopic.MedicationCompliance),
            HLInfoContent.Section.method(MedicalSourceTopic.Correlations).takeIf { showsCorrelation },
        ),
    )

    fun workouts(): HLInfoContent =
        HLInfoContent(title = localized("Workouts"), identifier = "insights.workouts.info.sheet", about = localized("insights.workouts.info.about"))

    fun ecg(): HLInfoContent = HLInfoContent(
        title = localized("insights.ecg.title"), identifier = "insights.ecg.info.sheet", about = localized("insights.ecg.info.about"), topic = MedicalSourceTopic.EcgRhythm,
    )

    fun sleepStages(): HLInfoContent = HLInfoContent(
        title = localized("sleep.hypnogram.title"), identifier = "sleep.hypnogram.info.sheet", about = localized("sleep.hypnogram.info.about"), topic = MedicalSourceTopic.SleepRhythm,
    )
}
