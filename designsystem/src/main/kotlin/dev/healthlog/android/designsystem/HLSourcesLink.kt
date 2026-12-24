package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.medicalsources.methodologyKey
import dev.healthlog.android.medicalsources.sources

object HLSourcesLink {
    sealed interface Style {
        data object Caption : Style

        /** The citation is the caption: a guideline's name that already states what a classification rests on. */
        data class CaptionText(val text: String) : Style
    }

    fun isRenderable(topic: MedicalSourceTopic): Boolean =
        MedicalSourceCatalog.sources(topic).isNotEmpty() || MedicalSourceCatalog.methodologyKey(topic) != null

    fun identifier(topic: MedicalSourceTopic): String = "sources.${topic.accessibilitySuffix}"
}

/** The calm "Sources" control under a medical statement. A topic with neither references nor a method draws nothing. */
@Composable
fun HLSourcesLink(topic: MedicalSourceTopic, modifier: Modifier = Modifier, style: HLSourcesLink.Style = HLSourcesLink.Style.Caption) {
    if (!HLSourcesLink.isRenderable(topic)) return
    val stack = LocalHlSheetStack.current
    var isPresented by remember { mutableStateOf(false) }
    val spoken = localizedString("sources.link.a11y")
    val open: () -> Unit = {
        if (stack != null) {
            val content = HLInfoContent.sources(topic)
            stack.push(content.title) { HLInfoPage(content) }
        } else {
            isPresented = true
        }
    }
    Button(open, modifier.testTag(HLSourcesLink.identifier(topic)).semantics { contentDescription = spoken }) {
        Row(Modifier.padding(vertical = HLSpace.xs), horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs), verticalAlignment = Alignment.CenterVertically) {
            val book = @Composable { ink: androidx.compose.ui.graphics.Color -> Image("text.book.closed", Modifier.clearAndSetSemantics {}, Font.hlCaption2, ink) }
            when (style) {
                HLSourcesLink.Style.Caption -> {
                    book(HLText.secondary)
                    Text(localizedString("sources.link.label"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
                }
                is HLSourcesLink.Style.CaptionText -> {
                    Text(style.text, font = Font.hlCaption, foregroundStyle = HLText.tertiary)
                    book(HLText.tertiary)
                }
            }
        }
    }
    Sheet(isPresented, { isPresented = false }) { HLInfoSheet(HLInfoContent.sources(topic)) }
}

// inlined: HLSpace.xxs 1 of 2, font hlCaption2 1 of 2: one row for both orders of book and words
// omitted: HLSpace.md 0 of 1: the reach of the tap area; Android takes taps up to 48 dp around it
// omitted: hlAnchored: a popover in a regular window of an iPad; here it is the sheet above
