package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLChartStyle
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.height
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.insights.sub.InsightsScoreRowLayout
import dev.healthlog.android.screens.insights.sub.InsightsScoreTile

/** The first look at the overview while nothing is known yet. */
@Composable
fun InsightsSkeletonContent() = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap), Alignment.CenterVertically) {
            HLSkeleton(HLSkeleton.Shape.circle, width = 92.dp, height = 92.dp)
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 100.dp, height = 28.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 180.dp, height = 12.dp)
            }
        }
    }
    repeat(2) {
        HLCard {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 120.dp, height = 16.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 80.dp, height = 28.dp)
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 100.dp, height = 12.dp)
                }
                HLSkeleton(HLSkeleton.Shape.capsule, width = 220.dp, height = 12.dp)
            }
        }
    }
    HLCard {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            HLSkeleton(HLSkeleton.Shape.capsule, width = 160.dp, height = 16.dp)
            HLSkeleton(HLSkeleton.Shape.rect, height = HLChartStyle.heightCompact, cornerRadius = 12.dp)
            HLSkeleton(HLSkeleton.Shape.capsule, width = 200.dp, height = 12.dp)
        }
    }
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
            HLSkeleton(HLSkeleton.Shape.circle, width = 24.dp, height = 24.dp)
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 200.dp, height = 14.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 12.dp)
            }
        }
    }
}

/** The tiles of the scores while the server still works them out: three beside each other, so nothing moves when they come. */
@Composable
fun InsightsScoreCardsSkeleton() {
    val preparing = localizedString("insights.overview.derived.preparing")
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = preparing
            testTag = "insights.overview.derived.preparing"
        },
        Arrangement.spacedBy(InsightsScoreRowLayout.gap),
    ) {
        repeat(3) {
            HLCard(modifier = Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
                    HLSkeleton(HLSkeleton.Shape.circle, width = InsightsScoreTile.ringDiameter, height = InsightsScoreTile.ringDiameter)
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 56.dp, height = 12.dp)
                }
            }
        }
    }
}

// inlined: cards: InsightsSkeletonContent, one column on a phone
// omitted: HLPageFlow, hlPageColumn: a wide window; the phone has one column
