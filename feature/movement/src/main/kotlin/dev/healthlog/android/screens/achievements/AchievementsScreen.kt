package dev.healthlog.android.screens.achievements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRoleSpec.Tone
import dev.healthlog.android.designsystem.HLUnit
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.HLValueText
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Achievement
import dev.healthlog.android.stores.AchievementsStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.Task

/** The badges: how many are earned, and all of them in a grid. A tap opens one. */
@Composable
fun AchievementsScreen(store: AchievementsStore, onBack: () -> Unit) {
    var selected: Achievement? by remember { mutableStateOf(null) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(store) { store.revalidateIfStale() }
    OnChange(selected?.id) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    HLNavigationPage(onBack, title = localizedString("achievements.title")) {
        HlErrorBannerOverlay(store.error, retry = { Task { store.load() } }) {
            HlPullToRefresh({ store.load() }) {
                HLPage {
                    HLStateContainer(
                        AchievementsScreen.loadPhase(store),
                        skeleton = { Skeleton() },
                        empty = {
                            HLEmptyState(
                                "trophy.fill", localizedString("No achievements yet"), Modifier.testTag("achievements.empty"),
                                message = localizedString("Log values or take medications — badges unlock step by step."),
                            )
                        },
                    ) { Badges(store) { selected = it } }
                }
            }
        }
    }
    Sheet(selected, onDismiss = { selected = null }) { AchievementDetailSheet(it) }
}

object AchievementsScreen {
    fun loadPhase(store: AchievementsStore): HLLoadPhase = when {
        store.achievements.isNotEmpty() || store.error != null -> HLLoadPhase.Loaded
        store.isLoading -> HLLoadPhase.Loading
        else -> HLLoadPhase.Empty
    }

    internal fun progress(store: AchievementsStore): Double = if (store.totalPoints > 0) store.earnedPoints.toDouble() / store.totalPoints else 0.0
}

@Composable
private fun Badges(store: AchievementsStore, open: (Achievement) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
    ProgressStrip(store)
    AchievementGrid { for (achievement in store.achievements) key(achievement.id) { AchievementMedallionButton(achievement) { open(achievement) } } }
    HLSyncStatusFooter(screenLoading = store.isLoading)
}

@Composable
private fun ProgressStrip(store: AchievementsStore) {
    val earned = localizedString("%lld of %lld points earned", store.earnedPoints, store.totalPoints)
    HLSectionHeader(localizedString("Progress"), rank = HLSectionRank.area)
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            HLValueText(store.unlockedCount.toDouble(), store.totalCount.toDouble(), HLUnit.Plain, size = HLValueSize.tile, fractionDigits = 0..0)
            HLBadge(HLNumberFormat.percentFraction(AchievementsScreen.progress(store)), icon = "trophy.fill", tone = HLBadge.Tone.warning)
        }
        if (store.totalPoints > 0) {
            Row(Modifier.clearAndSetSemantics { contentDescription = earned }, Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                Image("star.circle.fill", font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLText.secondary)
                Text(localizedString("%lld / %lld points", store.earnedPoints, store.totalPoints), font = Font.hlCaption.weight(Font.Weight.medium), foregroundStyle = HLText.secondary)
            }
        }
        ProgressView(AchievementsScreen.progress(store), Modifier.semantics { contentDescription = earned })
    }
}

@Composable
private fun Skeleton() {
    val loading = localizedString("Loading achievements")
    val capsule = HLSkeleton.Shape.capsule
    Column(Modifier.clearAndSetSemantics { contentDescription = loading }, Arrangement.spacedBy(HLSpace.md)) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLSkeleton(capsule, width = 96.dp, height = 10.dp)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                HLSkeleton(capsule, width = 80.dp, height = 24.dp)
                HLSkeleton(capsule, width = 60.dp, height = 18.dp)
            }
            HLSkeleton(HLSkeleton.Shape.rect, Modifier.fillMaxWidth(), height = 4.dp, cornerRadius = 2.dp)
        }
        AchievementGrid {
            repeat(9) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterHorizontally) {
                    HLSkeleton(HLSkeleton.Shape.circle, width = 72.dp, height = 72.dp)
                    HLSkeleton(capsule, width = 68.dp, height = 10.dp)
                }
            }
        }
    }
}

// inlined: isShowingInitialSkeleton, skeletonGrid, progressStripSkeleton, grid, emptyState, progressValue, percentLabel: in the functions above
// inlined: ErrorBanner: HlErrorBannerOverlay
// omitted: hlAnchored: the sheet as a popover beside the badge on an iPad
// inlined: HLSpace.sm 2 of 3: the gap of HLPage
