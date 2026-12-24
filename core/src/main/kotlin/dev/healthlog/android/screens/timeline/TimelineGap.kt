package dev.healthlog.android.screens.timeline

import dev.healthlog.android.models.TimelineLaneKey
import dev.healthlog.android.models.TimelineReadiness
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.localized

/**
 * The empty lanes the app can say something about and lead on from, in the order
 * of the server. A lane that only carries little is not one, and neither is a
 * gap this app does not know.
 */
val TimelineReadiness.emptyLanes: List<TimelineGap>
    get() = lanes.filter { it.status == "empty" }.mapNotNull { lane -> lane.gaps.firstNotNullOfOrNull { TimelineGap.entries.fromRawValue(it) } }

/** Why a lane is empty: one sentence and where to fill it. */
enum class TimelineGap(override val rawValue: String) : RawRepresentable {
    valuesEmpty("valuesEmpty"),
    lifeEventsEmpty("lifeEventsEmpty"),
    illnessEmpty("illnessEmpty"),
    seizuresEmpty("seizuresEmpty"),
    vaccinationsEmpty("vaccinationsEmpty"),
    visitsEmpty("visitsEmpty"),
    labsEmpty("labsEmpty"),
    ;

    val id: String
        get() = rawValue

    /** Where a tap leads. */
    sealed interface Target {
        /** The form of a life event, right here. */
        data object AddLifeEvent : Target

        /** The connections in the settings: values come from there. */
        data object Integrations : Target

        /** The page of an area. iOS names it by its place in the sidebar of the iPad. */
        data class Section(val lane: TimelineLaneKey) : Target
    }

    val target: Target
        get() = when (this) {
            valuesEmpty -> Target.Integrations
            lifeEventsEmpty -> Target.AddLifeEvent
            illnessEmpty -> Target.Section(TimelineLaneKey.illness)
            seizuresEmpty -> Target.Section(TimelineLaneKey.seizures)
            vaccinationsEmpty -> Target.Section(TimelineLaneKey.vaccinations)
            visitsEmpty -> Target.Section(TimelineLaneKey.visits)
            labsEmpty -> Target.Section(TimelineLaneKey.labs)
        }

    val sentence: String
        get() = localized(
            when (this) {
                valuesEmpty -> "timeline.gaps.valuesEmpty"
                lifeEventsEmpty -> "timeline.gaps.lifeEventsEmpty"
                illnessEmpty -> "timeline.gaps.illnessEmpty"
                seizuresEmpty -> "timeline.gaps.seizuresEmpty"
                vaccinationsEmpty -> "timeline.gaps.vaccinationsEmpty"
                visitsEmpty -> "timeline.gaps.visitsEmpty"
                labsEmpty -> "timeline.gaps.labsEmpty"
            },
        )

    /** What to do about it. */
    val step: String
        get() = localized(
            when (this) {
                valuesEmpty -> "timeline.gaps.step.valuesEmpty"
                lifeEventsEmpty -> "timeline.gaps.step.lifeEventsEmpty"
                illnessEmpty -> "timeline.gaps.step.illnessEmpty"
                seizuresEmpty -> "timeline.gaps.step.seizuresEmpty"
                vaccinationsEmpty -> "timeline.gaps.step.vaccinationsEmpty"
                visitsEmpty -> "timeline.gaps.step.visitsEmpty"
                labsEmpty -> "timeline.gaps.step.labsEmpty"
            },
        )
}

// omitted: symbol: the picture of a lane stands in the wording of the timeline and comes with its page
