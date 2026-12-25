package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLText

/** The curve of a recording in one stroke, without a grid that would invite to measure it. */
@Composable
fun EcgWaveformView(samples: List<Double>, accessibilityDescription: String) {
    val ink = HLText.primary
    Canvas(Modifier.fillMaxWidth().height(160.dp).clearAndSetSemantics { contentDescription = accessibilityDescription }) {
        drawPath(EcgWaveformMath.path(samples, size, verticalInset = 8.dp.toPx()), ink, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

object EcgWaveformMath {
    /** From 0 to 1 over the span of the samples. A flat line stands in the middle. */
    fun normalized(samples: List<Double>): List<Double> {
        val low = samples.minOrNull() ?: return emptyList()
        val span = samples.max() - low
        return if (span > 0) samples.map { (it - low) / span } else samples.map { 0.5 }
    }

    fun points(samples: List<Double>, `in`: Size, verticalInset: Float): List<Offset> {
        if (samples.size < 2 || `in`.width <= 0 || `in`.height <= 0) return emptyList()
        val usable = maxOf(1f, `in`.height - 2 * verticalInset)
        val step = `in`.width / (samples.size - 1)
        return normalized(samples).mapIndexed { index, value -> Offset(index * step, verticalInset + (1 - value.toFloat()) * usable) }
    }

    fun path(samples: List<Double>, `in`: Size, verticalInset: Float): Path = Path().apply {
        points(samples, `in`, verticalInset).forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
    }
}
// inlined: traceHeight, strokeWidth, verticalInset: EcgWaveformView
