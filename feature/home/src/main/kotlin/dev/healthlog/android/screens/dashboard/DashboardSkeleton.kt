package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace

/** The outline of the page while its first summary is on the way. */
@Composable
fun SkeletonContent(modifier: Modifier = Modifier) = Column(modifier.testTag("dashboard.skeleton"), verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
    HLCard {
        Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap), verticalAlignment = Alignment.CenterVertically) {
            HLSkeleton(HLSkeleton.Shape.circle, width = 92.dp)
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 100.dp, height = 28.dp)
                HLSkeleton(HLSkeleton.Shape.capsule, width = 180.dp, height = 12.dp)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        repeat(5) {
            HLCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
                    HLSkeleton(HLSkeleton.Shape.circle, width = 28.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                        HLSkeleton(HLSkeleton.Shape.capsule, width = 90.dp, height = 12.dp)
                        HLSkeleton(HLSkeleton.Shape.capsule, width = 130.dp, height = 24.dp)
                    }
                    HLSkeleton(HLSkeleton.Shape.capsule, width = 44.dp, height = 12.dp)
                }
            }
        }
    }
}
