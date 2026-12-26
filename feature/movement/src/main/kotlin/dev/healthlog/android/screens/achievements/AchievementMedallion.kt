package dev.healthlog.android.screens.achievements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceTransparency
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.LucideToSF
import dev.healthlog.android.designsystem.ShadowToken
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.hlShadow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.designsystem.strokeBorder
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded

/** A badge: a ring of light around its sign once it is earned, a dashed one before. */
@Composable
fun AchievementMedallion(achievement: Achievement, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally) {
    val textStyle = Font.TextStyle.title2
    AchievementCoin(achievement, scaledMetric(72.dp, textStyle), scaledMetric(28.dp, textStyle), AchievementCoin.Ring(earned = 3.dp, locked = 1.5.dp, dash = 3.dp), AchievementCoin.Glow(0.18, 8.dp, 4.dp))
    Text(
        if (achievement.isHiddenPlaceholder) localizedString("Secret") else achievement.title,
        font = Font.hlCaption.weight(Font.Weight.medium), foregroundStyle = if (achievement.unlocked) HLText.primary else HLText.secondary,
        lineLimit = 2, minimumScaleFactor = 0.85f, multilineTextAlignment = TextAlign.Center,
    )
}

/** The round part, in the grid and large in the sheet. */
@Composable
internal fun AchievementCoin(achievement: Achievement, size: Dp, glyph: Dp, ring: AchievementCoin.Ring, glow: AchievementCoin.Glow) {
    val brand = HLAccent.userBrandTint
    val separator = HLColor.separator
    val glows = achievement.unlocked && !LocalAccessibilityReduceTransparency.current
    val round = when {
        achievement.unlocked ->
            Modifier.background(diagonal(brand.copy(alpha = 0.28f), brand.copy(alpha = 0.14f)), Circle).strokeBorder(diagonal(brand, brand.copy(alpha = 0.45f)), ring.earned, Circle)
        else -> Modifier.background(HLSurface.tertiary, Circle).drawBehind {
            val width = ring.locked.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(ring.dash.toPx(), ring.dash.toPx()))
            drawCircle(separator, (this.size.minDimension - width) / 2, style = Stroke(width, pathEffect = dash))
        }
    }
    Box(
        Modifier.size(size).then(if (glows) Modifier.hlShadow(ShadowToken(brand.opacity(glow.opacity), glow.radius, 0.dp, glow.drop), Circle) else Modifier).then(round),
        Alignment.Center,
    ) { Image(LucideToSF.map(AchievementCoin.iconName(achievement)), font = Font.system(glyph, Font.Weight.bold), foregroundStyle = if (achievement.unlocked) brand else HLText.tertiary) }
}

private fun diagonal(from: Color, to: Color): Brush = Brush.linearGradient(listOf(from, to), Offset.Zero, Offset.Infinite)

internal object AchievementCoin {
    data class Ring(val earned: Dp, val locked: Dp, val dash: Dp)

    data class Glow(val opacity: Double, val radius: Dp, val drop: Dp)

    /** A hidden badge gives nothing away. */
    fun iconName(achievement: Achievement): String = if (achievement.isHiddenPlaceholder) "HelpCircle" else achievement.iconName ?: "Trophy"
}

@Composable
fun AchievementMedallionButton(achievement: Achievement, onTap: () -> Unit) {
    val spoken = AchievementMedallionButton.spoken(achievement)
    val hint = localizedString(
        when {
            achievement.unlocked -> "Double-tap for details and to share."
            achievement.isHiddenPlaceholder -> "Mysterious achievement — discover it"
            else -> "Not unlocked yet. Double-tap to view progress."
        },
    )
    Button(
        onTap,
        Modifier.testTag("achievements.badge.${achievement.id}").clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            onClick(hint) { onTap(); true }
        },
        style = hlPressable(),
    ) { AchievementMedallion(achievement) }
}

object AchievementMedallionButton {
    fun spoken(achievement: Achievement): String {
        val points = achievement.points ?: 0
        return listOfNotNull(
            if (achievement.isHiddenPlaceholder) null else localized("Achievement"),
            if (achievement.isHiddenPlaceholder) localized("Secret achievement") else achievement.title,
            when {
                achievement.unlocked -> localized("earned")
                achievement.isHiddenPlaceholder -> null
                else -> localized("%lld percent progress", (achievement.progress * 100).rounded().toInt())
            },
            if (points > 0 && achievement.unlocked) localized("%lld points", points) else null,
        ).joinToString(", ")
    }
}

/** The grid of the badges and of what stands in for them while they load. */
@Composable
fun AchievementGrid(content: @Composable () -> Unit) = HLAdaptiveGrid(
    AchievementGrid.minimumWidth, HLAdaptiveGrid.maximumColumns(AchievementGrid.maximumColumns, at = LocalDynamicTypeSize.current), content = content,
)

object AchievementGrid {
    val minimumWidth = 98.dp
    const val maximumColumns = 5
}

// omitted: tooltipLabel: a pointer that rests on it shows nothing here; the sheet says it
// inlined: medallion, ring, label, fill, glyphColor, visibleIconName, medallionSize, glyphSize: AchievementCoin
// inlined: visibleTitle, accessibilityLabel, accessibilityHint, layout: in the functions above
