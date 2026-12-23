package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.medicalsources.MedicalSourceTopic

/** The name of a guideline on a status card, which opens its sources. Without a topic it stays a text. */
@Composable
fun HLSourcesGuidelineCaption(caption: String, topic: MedicalSourceTopic?, modifier: Modifier = Modifier) {
    if (topic != null && HLSourcesLink.isRenderable(topic)) {
        HLSourcesLink(topic, modifier, HLSourcesLink.Style.CaptionText(caption))
    } else {
        Text(caption, HLTextRole.footnote, modifier)
    }
}
