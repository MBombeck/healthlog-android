package dev.healthlog.android.screens.labs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.SystemColor
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic

/**
 * Where a reference range comes from, with its sources, on every page that
 * states a verdict. At the accessibility sizes the link stands under the words:
 * side by side both broke into syllables.
 */
@Composable
fun LabReferenceSourceLine(topic: MedicalSourceTopic) {
    val caption = localizedString("labs.detail.reference.caption")
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            Text(caption, HLTextRole.rowSubtitle)
            HLSourcesLink(topic)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(caption, HLTextRole.rowSubtitle, Modifier.weight(1f))
            HLSourcesLink(topic)
        }
    }
}

/** The head of a section that is a sentence: read to its end, not cut like a title. */
@Composable
internal fun SentenceHeader(sentence: String) = Text(
    sentence, Modifier.padding(start = HLLayout.cardInset, top = HLSpace.sm, end = HLLayout.cardInset, bottom = HLSpace.sm).semantics { heading() },
    font = Font.hlFootnote, foregroundStyle = SystemColor.secondaryLabel,
)

// inlined: LabFormField: HLFormField, which it only names again
// inlined: HLFormField: used by its own name
