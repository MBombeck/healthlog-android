package dev.healthlog.android.screens.coach

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.font

object CoachBubble {
    /** The room that stays free on the other side. */
    val freeSide = HLSpace.xxl
}

/**
 * One message of a conversation with the coach, the same in the live sheet and
 * in a past conversation. The person's words stand at the trailing edge on the
 * recessed surface, the coach's at the leading edge on its always dark one.
 *
 * A bubble is as wide as its words and always leaves room on the other side.
 */
@Composable
fun CoachBubble(text: AnnotatedString, isUser: Boolean, modifier: Modifier = Modifier) = Box(
    modifier.fillMaxWidth().padding(start = if (isUser) CoachBubble.freeSide else 0.dp, end = if (isUser) 0.dp else CoachBubble.freeSide),
    if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
) {
    Text(
        text,
        Modifier
            .background(if (isUser) HLSurface.tertiary else HLColor.surfaceCanonicalDracula, RoundedRectangle(HLRadius.md))
            .padding(horizontal = HLSpace.md, vertical = HLSpace.sm),
        HLTextRole.fieldText.font, if (isUser) HLText.primary else HLColor.aiHeroInk,
    )
}
