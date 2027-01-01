package dev.healthlog.android.designsystem

import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import dev.healthlog.android.services.HLLog
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * `Image(systemName:)`: a symbol by its Apple name, as big and as heavy as the
 * [font] says. The drawing is a Material symbol (port/symbols/map.txt). It
 * stands in a frame of the size the symbol has on iOS and has the same
 * baseline, so the texts around it keep their place.
 */
@Composable
fun Image(
    systemName: String,
    modifier: Modifier = Modifier,
    font: Font = LocalFont.current,
    foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle,
    /** `.symbolVariant(.fill)`: the filled drawing, if there is one. */
    filled: Boolean = false,
    /** `.imageScale(_:)`: 1 is medium, 0.8 small. */
    imageScale: Float = 1f,
    /** Drawn over the symbol, in the units of its drawing: 960 to a side. */
    over: (DrawScope.() -> Unit)? = null,
) {
    val resources = LocalResources.current
    val symbol = remember(systemName, font.weight, filled) {
        val variant = if (filled) HLSymbols.find(resources, "$systemName.fill", font.weight, report = false) else null
        variant ?: HLSymbols.find(resources, systemName, font.weight)
    } ?: return
    val size = font.shownSize * imageScale
    val measurePolicy = remember(symbol, size) { SymbolMeasurePolicy(symbol, size) }
    Layout(
        content = {},
        modifier = modifier.drawBehind { draw(symbol, size, foregroundStyle, over) },
        measurePolicy = measurePolicy,
    )
}

/** `Image(systemName:).resizable().scaledToFit()`: the drawing as large as the room it gets, not as a text. */
@Composable
fun ResizableImage(systemName: String, modifier: Modifier = Modifier, foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle) {
    val resources = LocalResources.current
    val symbol = remember(systemName) { HLSymbols.find(resources, systemName, Font.Weight.regular) } ?: return
    Spacer(modifier.drawBehind { draw(symbol, min(size.width / symbol.width, size.height / symbol.height).toDp(), foregroundStyle) })
}

/** The drawing as a picture for the system, which draws outside of the app: a square of [side] pixels, the symbol as large as [share] of it. */
fun symbolBitmap(resources: Resources, systemName: String, side: Int, share: Float, ink: Color, ground: Color): Bitmap {
    val bitmap = createBitmap(side, side)
    val symbol = HLSymbols.find(resources, systemName, Font.Weight.regular) ?: return bitmap
    val points = side * share / maxOf(symbol.width, symbol.height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(side.toFloat(), side.toFloat())) {
        drawRect(ground)
        draw(symbol, points.toDp(), ink)
    }
    return bitmap
}

private class SymbolMeasurePolicy(private val symbol: HLSymbol, private val size: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val height = (size * symbol.height).roundToPx()
        val width = constraints.constrainWidth((size * symbol.width).roundToPx())
        val room = constraints.constrainHeight(height)
        val baseline = (room - height) / 2 + height - (size * symbol.baseline).roundToPx()
        return layout(width, room, mapOf(FirstBaseline to baseline, LastBaseline to baseline)) {}
    }

    private fun Constraints.constrainWidth(width: Int) = width.coerceIn(minWidth, maxWidth)
    private fun Constraints.constrainHeight(height: Int) = height.coerceIn(minHeight, maxHeight)
}

private fun DrawScope.draw(symbol: HLSymbol, fontSize: Dp, color: Color, over: (DrawScope.() -> Unit)? = null) {
    val points = fontSize.toPx()
    val left = (size.width - symbol.width * points) / 2 + symbol.ink[0] * points
    val top = (size.height - symbol.height * points) / 2 + symbol.ink[1] * points
    val width = (symbol.ink[2] - symbol.ink[0]) * points
    val height = (symbol.ink[3] - symbol.ink[1]) * points
    val drawn = symbol.box
    val factor = min(width / (drawn[2] - drawn[0]), height / (drawn[3] - drawn[1]))
    withTransform({
        translate(left + (width - (drawn[2] - drawn[0]) * factor) / 2, top + (height - (drawn[3] - drawn[1]) * factor) / 2)
        scale(factor, factor, pivot = androidx.compose.ui.geometry.Offset.Zero)
        translate(-drawn[0], -drawn[1])
    }) {
        drawPath(symbol.path, color)
        over?.invoke(this)
    }
}

/** Measures are parts of the text size, [box] and [path] units of the drawing. */
internal class HLSymbol(
    val width: Float,
    val height: Float,
    /** From the lower edge up. */
    val baseline: Float,
    /** The part of the frame the Apple symbol fills: left, top, right, bottom. */
    val ink: List<Float>,
    /** The part of the drawing that is filled. */
    val box: List<Float>,
    val path: Path,
)

/** Names that were asked for and have no drawing. A capture fails when there is one. */
val HLMissingSymbols: MutableSet<String> = ConcurrentHashMap.newKeySet()

/** res/raw/hl_symbols.txt, written by port/symbols/build.py. Paths are read when they are first drawn. */
internal object HLSymbols {
    @Volatile
    private var lines: Map<String, String>? = null
    private val read = ConcurrentHashMap<String, HLSymbol>()

    fun find(resources: Resources, name: String, weight: Font.Weight, report: Boolean = true): HLSymbol? {
        val key = "$name\t${weight.name}"
        read[key]?.let { return it }
        val line = lines(resources)[key]
        if (line == null) {
            if (report && HLMissingSymbols.add(name)) HLLog.ui.error("No symbol for $name in port/symbols/map.txt")
            return null
        }
        return parse(line).also { read[key] = it }
    }

    fun names(resources: Resources): Set<String> = lines(resources).keys.mapTo(mutableSetOf()) { it.substringBefore('\t') }

    private fun lines(resources: Resources): Map<String, String> = lines ?: resources.openRawResource(R.raw.hl_symbols).bufferedReader().useLines { all ->
        all.associate { line ->
            val end = line.indexOf('\t', line.indexOf('\t') + 1)
            line.substring(0, end) to line.substring(end + 1)
        }
    }.also { lines = it }

    private fun parse(line: String): HLSymbol {
        val (frame, box, path) = line.split('\t')
        val measures = frame.split(' ').map(String::toFloat)
        return HLSymbol(measures[0], measures[1], measures[2], measures.drop(3), box.split(' ').map(String::toFloat), PathParser().parsePathString(path).toPath())
    }
}

/** `Label(_:systemImage:)`: symbol and title side by side, the title's first line on the symbol's baseline. */
@Composable
fun Label(title: String, systemImage: String, modifier: Modifier = Modifier, font: Font = LocalFont.current, foregroundStyle: Color = dev.healthlog.android.designsystem.foregroundStyle) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Image(systemImage, Modifier.alignByBaseline(), font, foregroundStyle)
        Text(title, Modifier.alignByBaseline(), font, foregroundStyle)
    }
}
