package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationPlanHistory

/**
 * The plans a medication had before, a plain list under the courses: how often
 * and when, and from when to when it held. Nothing to tap; the plan in force
 * stands at the top of the page. Absent while there is none.
 */
@Composable
fun MedicationPlanHistoryCard(history: MedicationPlanHistory, oneShot: Boolean) {
    if (history.revisions.isEmpty()) return
    HLCard(localizedString("med.plan.history.title"), Modifier.testTag("med.plan.history")) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            for (revision in history.revisions) {
                key(revision.id) {
                    HLRowLayout(
                        MedicationPlanHistoryText.plan(revision, oneShot = oneShot),
                        Modifier.semantics(mergeDescendants = true) {},
                        subtitle = MedicationPlanHistoryText.span(revision),
                    )
                }
            }
        }
    }
}
