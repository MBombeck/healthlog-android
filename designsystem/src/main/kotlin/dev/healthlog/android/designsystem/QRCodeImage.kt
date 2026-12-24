package dev.healthlog.android.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.floor

object QRCodeImage {
    /** The squares of the code, without a margin. Null for a text that fits into none. The highest correction, as on iOS. */
    fun modules(payload: String): ByteMatrix? = if (payload.isEmpty()) null else try {
        Encoder.encode(payload, ErrorCorrectionLevel.H, mapOf(EncodeHintType.CHARACTER_SET to "ISO-8859-1")).matrix
    } catch (_: WriterException) {
        null
    }
}

/** A code for a camera: black on white in both appearances, each square a whole number of pixels. It is not read aloud; the same text stands beside it. */
@Composable
fun QRCodeImage(payload: String, modifier: Modifier = Modifier, side: Dp = 180.dp) {
    val code = remember(payload) { QRCodeImage.modules(payload) }
    val plate = modifier.clearAndSetSemantics {}.background(Color.White, RoundedRectangle(HLRadius.card)).padding(HLSpace.md)
    if (code == null) {
        Image("qrcode", plate.size(side), Font.hlIcon(side), Color.Black)
        return
    }
    Canvas(plate.size(side)) {
        val module = floor(size.minDimension / code.width).coerceAtLeast(1f)
        val start = (size.minDimension - module * code.width) / 2
        for (y in 0 until code.height) {
            for (x in 0 until code.width) {
                if (code.get(x, y).toInt() == 1) drawRect(Color.Black, Offset(start + x * module, start + y * module), Size(module, module))
            }
        }
    }
}

// omitted: makeCGImage, targetPixels: drawn as squares, no picture in between
