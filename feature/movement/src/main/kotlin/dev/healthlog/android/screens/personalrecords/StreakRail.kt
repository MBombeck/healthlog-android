package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.bleeding
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.util.rounded

/** The streaks in a row that is pulled sideways, from edge to edge. */
@Composable
fun StreakRail(streaks: List<PersonalRecord>, onTap: (PersonalRecord) -> Unit) = Row(
    Modifier.bleeding(HLLayout.pageMargin).horizontalScroll(rememberScrollState()).padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.xxs),
    Arrangement.spacedBy(HLSpace.sm),
) {
    for (record in streaks) key(record.id) { StreakCapsule(record) { onTap(record) } }
}

@Composable
private fun StreakCapsule(record: PersonalRecord, onTap: () -> Unit) {
    val metric = MetricTypeLocalisation.label(forType = record.base.metricType)
    val unit = record.base.unit.ifEmpty { localizedString("records.streak.unit") }
    val streak = "${record.base.value.rounded().toInt()} $unit"
    Button(
        onTap,
        Modifier.clearAndSetSemantics {
            contentDescription = "$metric: $streak"
            role = Role.Button
            onClick { onTap(); true }
        },
        style = HLPressableButtonStyle.hlRow,
    ) {
        Box(Modifier.heightIn(min = HLHitTarget.minimum), Alignment.Center) { HLBadge(HLRowDetail.joined(listOf(metric, streak)) ?: streak, icon = "flame.fill") }
    }
}
