package dev.healthlog.android.screens.achievements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPageActions
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlInsetPanel
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.models.AchievementFormat
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** One badge large, with the day it was earned or the way that is left. An earned one can be shared. */
@Composable
fun AchievementDetailSheet(achievement: Achievement) {
    val spoken = AchievementDetailSheet.spoken(achievement)
    val share = if (achievement.unlocked) {
        HLTabHeaderActions(listOf(HLTabHeaderAction.share(AchievementDetailSheet.shareMessage(achievement), identifier = "AchievementDetailSheet.share")))
    } else {
        null
    }
    HLSheetScaffold(AchievementDetailSheet.visibleTitle(achievement), trailing = share?.let { { HLPageActions(it) } }) {
        HLPage(Modifier.semantics { contentDescription = spoken }) {
            Box(Modifier.fillMaxWidth(), Alignment.Center) {
                val textStyle = Font.TextStyle.largeTitle
                AchievementCoin(
                    achievement, scaledMetric(140.dp, textStyle), scaledMetric(72.dp, textStyle), AchievementCoin.Ring(earned = 4.dp, locked = 2.dp, dash = 4.dp), AchievementCoin.Glow(0.22, 14.dp, 6.dp),
                )
            }
            Text(AchievementDetailSheet.status(achievement), Modifier.fillMaxWidth(), Font.hlSubhead, HLText.secondary)
            if (!achievement.isHiddenPlaceholder) Text(achievement.description, Modifier.fillMaxWidth(), Font.hlBody)
            if (!achievement.unlocked && !achievement.isHiddenPlaceholder && achievement.progress > 0) Progress(achievement)
            achievement.points?.takeIf { it > 0 }?.let { Points(it) }
        }
    }
}

@Composable
private fun Progress(achievement: Achievement) = Column(Modifier.fillMaxWidth().hlInsetPanel(), Arrangement.spacedBy(HLSpace.xs)) {
    val font = Font.hlCaption.weight(Font.Weight.semibold)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(localizedString("Progress"), font = font, foregroundStyle = HLText.secondary)
        Text(HLNumberFormat.percent((achievement.progress * 100).rounded().toInt()), font = font, foregroundStyle = HLText.secondary)
    }
    ProgressView(achievement.progress)
    AchievementDetailSheet.absoluteProgressLabel(achievement)?.let { Text(it, font = Font.hlCaption.monospacedDigit(), foregroundStyle = HLText.secondary) }
}

@Composable
private fun Points(points: Int) = Row(Modifier.fillMaxWidth().hlInsetPanel(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
    Image("star.circle.fill", font = Font.hlIcon(HLIconSize.lg, Font.Weight.bold), foregroundStyle = HLText.secondary)
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
        Text(localizedString("Points"), font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLText.secondary)
        HLValueText(points.toDouble(), HLUnit.Plain, size = HLValueSize.compact, fractionDigits = 0..0)
    }
}

object AchievementDetailSheet {
    fun visibleTitle(achievement: Achievement): String = if (achievement.isHiddenPlaceholder) localized("Secret achievement") else achievement.title

    internal fun status(achievement: Achievement): String {
        val earned = achievement.unlockedAt
        return when {
            achievement.unlocked && earned != null -> localized("Earned on %@", HLDateFormat.date(earned, style = HLDateFormat.Style.long))
            achievement.isHiddenPlaceholder -> localized("Mysterious achievement — discover it")
            else -> localized("Not unlocked yet")
        }
    }

    /** "12 / 30 days", null for a badge without a way to count. */
    fun absoluteProgressLabel(achievement: Achievement): String? {
        val current = achievement.current ?: return null
        val target = achievement.target?.takeIf { it > 0 } ?: return null
        val currentText = HLValueFormat.number(current, fractionDigits = 0..0)
        val targetText = HLValueFormat.number(target, fractionDigits = 0..0)
        return when (achievement.format) {
            AchievementFormat.percent -> "${HLNumberFormat.percent(current)} / ${HLNumberFormat.percent(target)}"
            AchievementFormat.days -> localized("%@ / %@ days", currentText, targetText)
            AchievementFormat.count, null -> "$currentText / $targetText"
        }
    }

    fun shareMessage(achievement: Achievement): String {
        val points = achievement.points ?: 0
        return if (points > 0) localized("achievement.share.withPoints %@ %lld", achievement.title, points) else localized("achievement.share.noPoints %@", achievement.title)
    }

    internal fun spoken(achievement: Achievement): String {
        val points = achievement.points ?: 0
        return listOfNotNull(
            localized("achievement.a11y.prefix"),
            visibleTitle(achievement),
            // A hidden one says no more than that.
            if (achievement.isHiddenPlaceholder && achievement.unlockedAt == null) null else status(achievement),
            if (points > 0) localized("%lld points", points) else null,
        ).joinToString(". ")
    }
}

// inlined: heroIcon, heroRing, heroFill, visibleIconName, iconSize, iconFrameSize: AchievementCoin
// inlined: statusLine, descriptionBlock, progressBlock, pointsBlock, progressPercentLabel, accessibilityLabel: in the functions above
// omitted: symbolEffect: the sign bounces once when the badge was earned; symbols here have no such effect
// inlined: hlPageActions: the actions of HLSheetScaffold
// inlined: HLSpace.xs 1 of 2, font hlSubhead 1 of 3, font hlCaption 3 of 4: HLKeyValueRow, HLFactRow and the footnote have them
