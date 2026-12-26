package dev.healthlog.android.screens.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString

/**
 * Stands on the overview while the coach only waits for a consent that is
 * missing or was declined once: without it there is no way back to the coach.
 *
 * [onDismiss] puts the card away for the account, here and in the browser. It
 * is null on a server that keeps no closed hints. Putting the card away is no
 * answer to the question of consent.
 */
@Composable
fun CoachReengageCard(onDismiss: (() -> Unit)?, action: () -> Unit) = HLCard(
    localizedString("coach.reengage.title"), Modifier.testTag("InsightsScreen.coachReengageCard"),
    trailing = onDismiss?.let {
        { HLDismissButton(Modifier.testTag("InsightsScreen.coachReengageCard.dismiss"), localizedString("coach.reengage.dismiss"), it) }
    },
) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("coach.reengage.body"), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
        HLButton(localizedString("Enable the coach"), Modifier.testTag("InsightsScreen.coachReengageCard.button"), action = action)
    }
}
