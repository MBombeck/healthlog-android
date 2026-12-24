package dev.healthlog.android.screens.cycle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.cycle.CycleStartNotice

/** One line over the calendar when the server merged two starts or gave one back. It stays until it was read. */
@Suppress("DEPRECATION") // announceForAccessibility: a live region says nothing about a line that is new
@Composable
internal fun CycleStartNoticeRow(notice: CycleStartNotice, onDismiss: () -> Unit) {
    val sentence = notice.sentence()
    val view = LocalView.current
    LaunchedEffect(notice.id) { view.announceForAccessibility(sentence) }
    Row(Modifier.fillMaxWidth().testTag("cycle.startNotice"), Arrangement.spacedBy(HLSpace.sm), Alignment.Top) {
        // The cross stands beside the first line.
        Text(sentence, HLTextRole.prose, Modifier.weight(1f).padding(top = 11.dp))
        HLDismissButton(Modifier.testTag("cycle.startNotice.dismiss"), label = localizedString("cycle.startNotice.dismiss"), action = onDismiss)
    }
}

// inlined: HLIconButton: HLDismissButton is one
