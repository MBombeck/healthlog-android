package dev.healthlog.android.screens.charts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text

/** "Stand 14:32": the values under it are the last ones known, not those of now. */
@Composable
fun StoredStateLine(text: String?) {
    if (text != null) Text(text, HLTextRole.note, Modifier.fillMaxWidth().testTag("metric.storedState"))
}
// omitted: hlAnimation: the line comes and goes with the values under it
