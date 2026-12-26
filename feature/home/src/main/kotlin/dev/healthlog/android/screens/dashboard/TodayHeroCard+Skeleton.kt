package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HlContainerGap
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.util.localized

/** The words of the hero this app brings itself. The texts of a hint come from the server in the language of the person. */
object TodayHeroCopy {
    val scoreLabel: String get() = localized("daily.today.scoreLabel")

    /** The one word under the ring while the sleep of the night is missing. */
    val provisional: String get() = localized("daily.today.scoreProvisional")
    val worthALook: String get() = localized("daily.today.worthALook")
    val errorTitle: String get() = localized("daily.today.error")
    val retry: String get() = localized("daily.today.retry")

    fun ringLink(metric: String): String = localized("daily.today.ringLink", metric)

    const val fallbackActionKey = "daily.action.viewMilestone"

    /** The word of an action by the key of the server. A key this app does not know is "View", never the raw key. */
    fun actionLabel(labelKey: String): String {
        val resolved = if (labelKey.isEmpty()) labelKey else localized(labelKey)
        return if (resolved == labelKey) localized(fallbackActionKey) else resolved
    }
}

/** The outline of the hero while it loads: the live card with blocks in the place of its words, and one hint under it. */
@Composable
fun TodayHeroSkeleton(modifier: Modifier = Modifier) = Redacted(modifier.testTag("dashboard.todayHero.skeleton")) {
    HlContainerGap(HLLayout.cardGap) {
        Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
            TodayHeroCard(TodayHeroSkeleton.placeholderDigest, onRingTap = {}, isPlaceholder = true)
            TodayHeroWorthALookSection(listOf(TodayHeroSkeleton.placeholderHint), onAction = { _, _ -> }, onDismiss = {})
        }
    }
}

object TodayHeroSkeleton {
    /** Never read: the words are as long as the real ones. */
    val placeholderDigest = DailyDigest(
        generatedAt = "",
        phase = "final",
        sleepPending = false,
        score = DailyDigest.Score(value = 0.0, band = "", delta = null, steadyWeeks = 5),
        topSignal = null,
        briefingLead = null,
        line = "Placeholder lead of the day that runs long enough to wrap over three full lines of the card, " +
            "like the sentence the server sends on most mornings.",
        worthALook = emptyList(),
        today = listOf("medication", "sleep", "vitals").map { DailyDigest.TodayFact(it, "Placeholder", "Placeholder value", href = null, moduleKey = null) },
    )
    val placeholderHint = DailyPriorityItem(
        kind = "milestone",
        itemKey = null,
        title = "Placeholder title",
        body = "Placeholder text of one line",
        status = null,
        actions = emptyList(),
        moduleKey = null,
    )
}
// inlined: hint, heroCard: inside TodayHeroSkeleton
// inlined: local, localFormat: localized
// omitted: dismiss: nothing shows it, not on iOS either
// omitted: isShortWindow: the folded iPhone Duo and the windows of the iPad
// omitted: dismiss: nothing in the card reads it
