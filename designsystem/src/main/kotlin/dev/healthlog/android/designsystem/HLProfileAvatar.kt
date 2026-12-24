package dev.healthlog.android.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/** The picture of the account in a circle, or its initials. It says nothing aloud: whoever shows it names it. */
@Composable
fun HLProfileAvatar(size: Dp = 36.dp, initials: String, modifier: Modifier = Modifier, image: ImageBitmap? = null) = Box(
    modifier
        .clearAndSetSemantics {}
        .size(size)
        .clip(CircleShape)
        .background(HLSurface.tertiary)
        .strokeBorder(HLColor.separator.opacity(0.4), 0.5.dp, CircleShape),
    Alignment.Center,
) {
    if (image != null) {
        Image(image, contentDescription = null, Modifier.size(size), contentScale = ContentScale.Crop)
    } else {
        Text(
            initials.trimmingWhitespacesAndNewlines().ifEmpty { "?" },
            font = Font.system(size * 0.42f, Font.Weight.semibold, Font.Design.rounded),
            foregroundStyle = HLText.primary, lineLimit = 1, minimumScaleFactor = 0.6f,
        )
    }
}

// omitted: email: iOS keeps the parameter of an older picture service; nothing reads it
