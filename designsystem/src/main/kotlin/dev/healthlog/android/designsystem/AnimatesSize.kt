package dev.healthlog.android.designsystem

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/** As far as the shadow of a card reaches, and a little more. */
private val room = 24.dp

/**
 * `.animation(_:value:)` around cards that come, go or grow. `animateContentSize`
 * alone cuts off whatever is drawn past the edge, the shadow of a card and a
 * card that is being pulled; here the edge it cuts at lies [room] further out.
 */
fun Modifier.hlAnimatesSize(animation: FiniteAnimationSpec<IntSize>): Modifier = this
    .layout { measurable, constraints ->
        val reach = room.roundToPx()
        val content = measurable.measure(constraints.offset(2 * reach, 2 * reach))
        layout(content.width - 2 * reach, content.height - 2 * reach) { content.place(-reach, -reach) }
    }
    .animateContentSize(animation)
    .padding(room)
