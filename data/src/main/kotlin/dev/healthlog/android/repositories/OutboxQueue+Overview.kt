package dev.healthlog.android.repositories

import dev.healthlog.android.models.CoachAboutMeAdoptWrite
import dev.healthlog.android.models.CoachAboutMeDismissWrite
import dev.healthlog.android.models.InsightsLayout
import kotlinx.serialization.Serializable

/** What waits in the queue for the layout of Insights and the page about oneself. From `OutboxQueue+Payloads.swift` and `OutboxQueue+CoachAboutMe.swift`. */
internal object OverviewPayloads {
    @Serializable
    data class UpdateInsightsLayout(val layout: InsightsLayout)

    @Serializable
    data class CoachAboutMeAdopt(val write: CoachAboutMeAdoptWrite)

    @Serializable
    data class CoachAboutMeDismissQuestion(val write: CoachAboutMeDismissWrite)
}

// inlined: question, answer: inside `write`, which nothing but this app ever reads again
