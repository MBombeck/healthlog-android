package dev.healthlog.android.screens.cycle

import dev.healthlog.android.designsystem.CyclePhasePalette
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.util.localized

/** What the (i) of the page explains. */
internal object CycleInfo {
    fun content(phase: CyclePhasePalette.Phase?, showsPatterns: Boolean): HLInfoContent = HLInfoContent(
        title = localized("cycle.home.title"),
        identifier = "cycle.info.sheet",
        topic = MedicalSourceTopic.Cycle,
        sections = listOfNotNull(
            phase?.let { HLInfoContent.Section(localized(CyclePhaseExplainer.nameKey(it)), listOf(localized(CyclePhaseExplainer.bodyKey(it)))) },
            HLInfoContent.Section.method(topic = MedicalSourceTopic.Cycle),
            if (showsPatterns) HLInfoContent.Section(localized("cycle.insights.title"), listOf(localized("cycle.info.patterns"))) else null,
        ),
        learnMoreConcept = "CYCLE",
    )
}
