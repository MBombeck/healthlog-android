package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSheet
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSleepRatingFaces
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pageInsets
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveFailure
import dev.healthlog.android.util.Task

/** Five faces for last night. One tap saves and closes; a save that failed keeps the sheet, lets go of the face and says why. */
@Composable
fun SleepRatingAskSheet(
    /** Null when it is saved, else why not. */
    onRate: suspend (SleepRatingLevel) -> SleepRatingSaveFailure?,
) {
    val dismiss = LocalDismiss.current
    val density = LocalDensity.current
    var pending by remember { mutableStateOf<SleepRatingLevel?>(null) }
    var failure by remember { mutableStateOf<SleepRatingSaveFailure?>(null) }
    var contentHeight by remember { mutableStateOf(0.dp) }
    HLSheetScaffold(
        localizedString("sleep.rating.lastNight"),
        Modifier.testTag("sleep.rating.askSheet"),
        size = HLSheetSize.Fitted(SleepRatingAskSheet.sheetHeight(contentHeight)),
        isBusy = pending != null,
    ) {
        val insets = LocalSafeAreaInsets.current
        Column(
            // It scrolls, so the sheet cannot limit the height it is made from. The bar here is taller than the allowance.
            Modifier.verticalScroll(rememberScrollState()).padding(insets)
                .onSizeChanged { contentHeight = with(density) { it.height.toDp() } + insets.calculateTopPadding() - HLSheet.barAllowance }
                .padding(HLLayout.pageInsets),
            verticalArrangement = Arrangement.spacedBy(HLSpace.md),
        ) {
            HLSleepRatingFaces(pending, isEnabled = pending == null) { level ->
                pending = level
                failure = null
                Task {
                    failure = onRate(level)
                    if (failure == null) dismiss() else pending = null
                }
            }
            failure?.let { Text(it.message, HLTextRole.note, Modifier.testTag("sleep.rating.error").semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    }
}

object SleepRatingAskSheet {
    /** As tall as the faces and the bar over them. Before the first measure one row of faces. */
    fun sheetHeight(content: Dp): Dp = (if (content > 0.dp) content else HLHitTarget.minimum + HLSpace.lg * 2) + HLSheet.barAllowance
}
