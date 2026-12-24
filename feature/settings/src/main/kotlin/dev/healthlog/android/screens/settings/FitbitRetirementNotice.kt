package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.FitbitRetirement

/** The maker ends its service. The page says when, that everything stays, and what comes after it. */
@Composable
fun FitbitRetirementNotice(retirement: FitbitRetirement) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    Text(retirement.notice, HLTextRole.prose, Modifier.testTag("integration.fitbit.retired.notice"))
    Text(localizedString("integration.fitbit.retired.dataStays"), HLTextRole.rowSubtitle)
    if (retirement.pointsToGoogleHealth) {
        HLTextLink(localizedString("integration.fitbit.retired.guide"), FitbitRetirement.googleHealthGuideURL, Modifier.testTag("integration.fitbit.retired.guide"), Font.hlCaption)
    }
}

// omitted: accessibilityHint, integration_fitbit_retired_guide_hint: TalkBack says of every link that it opens
