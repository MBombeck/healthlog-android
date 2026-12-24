package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.localizedString

/** Why a card has no buttons: its doses come from the health data of an iPhone. */
@Composable
fun AppleHealthProvenanceBadge() = HLBadge(localizedString("medications.appleHealth.provenance"), icon = "heart.text.square.fill")

/**
 * The quiet note on a mirrored medication without a plan: the plan is set up
 * once here. It stands where a card says "As needed", so the card keeps its
 * shape. [setUp] adds the way there; the card of the list has none, all of it
 * opens the page that has it.
 */
@Composable
fun AppleHealthScheduleHint(medicationId: String, setUp: (() -> Unit)? = null) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        HLEmptyNote(
            localizedString("medications.appleHealth.scheduleHint"),
            Modifier.testTag("medications.appleHealth.scheduleHint.$medicationId"),
        )
        if (setUp != null) {
            HLLinkButton(
                localizedString("medications.appleHealth.scheduleHint.setUp"),
                Modifier.testTag("medications.appleHealth.scheduleHint.setUp"),
                alignment = HLLinkButton.Alignment.leading,
                action = setUp,
            )
        }
    }
