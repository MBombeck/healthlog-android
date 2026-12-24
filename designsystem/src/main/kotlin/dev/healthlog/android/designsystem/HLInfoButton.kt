package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

object HLInfoButton {
    enum class Style {
        /** An item of a bar that draws the glass itself. */
        toolbar,

        /** The glass circle of a header in the content, 44 pt. */
        circle,
    }
}

/**
 * The one (i) per screen: opens [HLInfoSheet] with everything the cards do not
 * say themselves. Inside a sheet it pushes the page. Content with nothing to
 * say draws no button at all.
 */
@Composable
fun HLInfoButton(content: HLInfoContent, accessibilityIdentifier: String, modifier: Modifier = Modifier, style: HLInfoButton.Style = HLInfoButton.Style.toolbar) {
    if (content.isEmpty) return
    val stack = LocalHlSheetStack.current
    var isPresented by remember { mutableStateOf(false) }
    val spoken = localizedString("info.button.a11y %@", content.title)
    Button(
        { if (stack != null) stack.push(content.title) { HLInfoPage(content) } else isPresented = true },
        modifier.testTag(accessibilityIdentifier).semantics { contentDescription = spoken },
    ) {
        when (style) {
            HLInfoButton.Style.toolbar -> HLBarSymbol("info.circle")
            HLInfoButton.Style.circle -> HlHeaderCircle { Image("info.circle", font = Font.hlTitle3, foregroundStyle = HLText.secondary) }
        }
    }
    Sheet(isPresented, { isPresented = false }) { HLInfoSheet(content) }
}

/** `.hlHeaderCircle()`: the glass circle of a page header's actions, in the size of [HLIconButton], so the circles of one header stay equal. */
@Composable
fun HlHeaderCircle(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val side = HLIconButton.side(scaledMetric(HLLayout.iconButton, relativeTo = Font.TextStyle.title3))
    // In a tab header's action group the group is the glass.
    val surface = if (LocalHlInHeaderActionGroup.current) modifier else modifier.hlGlassEffect(fallback = HLColor.backgroundEleva)
    Box(surface.size(side), contentAlignment = Alignment.Center) { content() }
}
// omitted: hlZoomSource, hlZoomTransition: a sheet rises from below, it does not grow out of the button
// omitted: hlAnchored: a popover in a regular window of an iPad; here it is the sheet above
