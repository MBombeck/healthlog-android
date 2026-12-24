package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp

object HLTextLink {
    /** Whether a link leaves the app: the web, mail, the phone. These carry the external sign. */
    fun isExternal(url: String?): Boolean = url?.substringBefore(':', "")?.lowercase() in listOf("http", "https", "mailto", "tel", "sms")

    /** How far the tap area reaches above and below a footnote line. Android's own reach is larger, so nothing is added. */
    val hitOutset: Dp = HLSpace.md

    /** The sign behind an external link, the same as in the accessory column. */
    const val externalSymbol = HLRowIndicator.externalSymbol
}

/** A reference inside running text or a footer. It keeps the size of the text around it and carries the external sign when it leaves the app. */
@Composable
fun HLTextLink(title: String, destination: String, modifier: Modifier = Modifier, font: Font = LocalFont.current) {
    val browser = LocalUriHandler.current
    // A tablet without a phone has nothing for `tel:`. iOS stays quiet then, Compose would throw.
    TextLink(title, HLTextLink.isExternal(destination), modifier, font) { runCatching { browser.openUri(destination) } }
}

/** A reference that opens something inside the app. */
@Composable
fun HLTextLink(title: String, modifier: Modifier = Modifier, font: Font = LocalFont.current, action: () -> Unit) = TextLink(title, false, modifier, font, action)

@Composable
private fun TextLink(title: String, external: Boolean, modifier: Modifier, font: Font, action: () -> Unit) {
    val semibold = font.weight(Font.Weight.semibold)
    Button(action, modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xxs), verticalAlignment = Alignment.CenterVertically) {
            HuggingText(title, Modifier.weight(1f, fill = false).alignByBaseline(), semibold, HLText.secondary)
            // .imageScale(.small)
            if (external) Image(HLTextLink.externalSymbol, Modifier.alignByBaseline().clearAndSetSemantics {}, semibold, HLText.secondary, imageScale = 0.8f)
        }
    }
}
