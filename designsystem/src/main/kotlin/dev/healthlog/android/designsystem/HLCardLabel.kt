package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * A small label inside a card, above the part of the card it names. A label
 * between cards is an [HLSectionHeader] of rank group. One line up to xxxLarge,
 * like every heading.
 */
@Composable
fun HLCardLabel(title: String, modifier: Modifier = Modifier) {
    val typeSize = LocalDynamicTypeSize.current
    Text(
        title,
        modifier.semantics { heading() },
        Font.hlFootnote.weight(Font.Weight.semibold),
        HLText.secondary,
        lineLimit = HLHeadingLine.lineLimit(typeSize),
        minimumScaleFactor = HLHeadingLine.scale(at = typeSize),
    )
}
