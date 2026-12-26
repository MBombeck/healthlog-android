package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.RawRepresentable

/** The tile-action tokens: identities a test can compare, not pixels. */
internal object HLTileAction {
    data class Tokens(val minHeight: Dp, val font: FontToken, val ink: InkToken, val hasFill: Boolean)

    enum class FontToken(override val rawValue: String) : RawRepresentable { hlSubhead("hlSubhead") }
    enum class InkToken(override val rawValue: String) : RawRepresentable { textPrimary("textPrimary") }

    /** The one shape of a tile action: 44 high, never larger than a card heading, monochrome, no fill. */
    val tokens = Tokens(minHeight = 44.dp, font = FontToken.hlSubhead, ink = InkToken.textPrimary, hasFill = false)

    /** How far a title on one line may shrink before the row stacks. */
    const val titleMinimumScale = 0.85f

    /** Whether a title wraps between its words instead of shrinking on one line. */
    fun wrapsTitle(at: DynamicTypeSize): Boolean = at.isAccessibilitySize

    /** "Take, Ramipril 5 mg": the button is heard alone, without the card around it. */
    fun spoken(title: String, subject: String?): String = if (subject == null) title else "$title, $subject"
}

/** One quick action at the foot of an object card. */
class HLTileActionItem(val title: String, val icon: String? = null, val identifier: String? = null, val action: () -> Unit) {
    val id: String get() = identifier ?: title
}
// omitted: Item: HLTileActionItem, since the namespace is internal and screens build items

/**
 * The quick actions at the foot of an object card: two or three buttons of
 * equal width, stacked when a label would break. From two modules of page
 * width on each is at most [HLLayout.actionMaxWidth] wide. [subject] is what they act on,
 * for somebody who hears the buttons of several cards; null only where the page
 * shows a single one. iOS 1.7 speaks the title alone.
 */
@Composable
fun HLTileActions(items: List<HLTileActionItem>, subject: String?, modifier: Modifier = Modifier, spacing: Dp = HLSpace.sm, enabled: Boolean = true) = HLTileActionRow(
    modifier, spacing, LocalDynamicTypeSize.current.let { typeSize -> pageWidthAnswer(typeSize) { HLLayout.actionWidthLimit(it, typeSize) } },
) {
    for (item in items) {
        val tagged = if (item.identifier != null) Modifier.testTag(item.identifier) else Modifier
        key(item.id) { HLTileActionButton(item.title, tagged, item.icon, enabled, spoken = HLTileAction.spoken(item.title, subject), action = item.action) }
    }
}

/** The quiet action inside a tile that must not out-shout the tile it belongs to. */
@Composable
fun HLTileActionButton(
    title: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    enabled: Boolean = true,
    spoken: String = title,
    action: () -> Unit,
) {
    val shape = RoundedRectangle(HLRadius.md)
    Button(action, modifier.semantics { contentDescription = spoken }, enabled) {
        Row(
            Modifier
                .fillMaxWidth()
                .strokeBorder(HLText.tertiary.opacity(0.25), 1.dp, shape)
                .padding(horizontal = HLSpace.lg)
                .heightIn(min = HLTileAction.tokens.minHeight),
            horizontalArrangement = Arrangement.spacedBy(HLSpace.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The symbol takes the font of the page, as on iOS where none is set for it.
            if (icon != null) Image(icon, foregroundStyle = HLText.primary)
            if (HLTileAction.wrapsTitle(LocalDynamicTypeSize.current)) {
                Box(Modifier.weight(1f, fill = false).padding(vertical = HLSpace.xs)) {
                    TextEnvironment(foregroundStyle = HLText.primary) { HLWholeWordText(title, font = Font.hlSubhead, alignment = Alignment.CenterHorizontally) }
                }
            } else {
                Text(
                    title,
                    Modifier.weight(1f, fill = false),
                    Font.hlSubhead,
                    HLText.primary,
                    lineLimit = 1,
                    minimumScaleFactor = HLTileAction.titleMinimumScale,
                    multilineTextAlignment = TextAlign.Center,
                )
            }
        }
    }
}
