package dev.healthlog.android.designsystem

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset

/**
 * `.padding(.top, a).padding(.bottom, b)` where either may be negative, which
 * Compose's own padding refuses: a header takes back what its container
 * already puts under it.
 */
internal fun Modifier.verticalPadding(top: Dp, bottom: Dp): Modifier = layout { measurable, constraints ->
    val above = top.roundToPx()
    val both = above + bottom.roundToPx()
    val content = measurable.measure(constraints.offset(vertical = -both))
    layout(content.width, constraints.constrainHeight(content.height + both)) { content.place(0, above) }
}

/**
 * `.fixedSize(horizontal: true, vertical: false)`: as wide as the content
 * wants to be on one line, whatever room it is offered.
 */
internal fun Modifier.fixedWidth(): Modifier = layout { measurable, constraints ->
    val width = measurable.maxIntrinsicWidth(constraints.maxHeight)
    val content = measurable.measure(Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = constraints.maxHeight))
    layout(content.width, content.height) { content.place(0, 0) }
}
