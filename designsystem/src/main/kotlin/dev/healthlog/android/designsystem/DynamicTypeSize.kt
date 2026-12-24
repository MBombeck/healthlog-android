package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.abs

/**
 * SwiftUI's text sizes, in its order, so `>=` works as in Swift. Each carries
 * the points of its body text.
 *
 * Android gives a scale, not a step, and the scale is no straight line: at
 * 200 % body text grows from 17 to 29, headings by less. So the step is the one
 * whose body text comes closest to what is on the screen. The layouts then turn
 * at the same text size as on iOS, and the largest steps do not occur.
 */
enum class DynamicTypeSize(private val bodySize: Float) {
    xSmall(14f),
    small(15f),
    medium(16f),
    large(BODY_SIZE),
    xLarge(19f),
    xxLarge(21f),
    xxxLarge(23f),
    accessibility1(28f),
    accessibility2(33f),
    accessibility3(40f),
    accessibility4(47f),
    accessibility5(53f),
    ;

    val isAccessibilitySize: Boolean
        get() = this >= accessibility1

    internal val scale: Float
        get() = bodySize / BODY_SIZE

    companion object {
        /** @param bodySize the height in dp that text of [BODY_SIZE] sp has on this device */
        fun of(bodySize: Float): DynamicTypeSize = entries.minBy { abs(it.bodySize - bodySize) }
    }
}

/** `.dynamicTypeSize(...largest)`: the words inside grow no further, because what they stand in does not grow. */
@Composable
fun DynamicTypeSizeLimit(largest: DynamicTypeSize, content: @Composable () -> Unit) {
    if (LocalDynamicTypeSize.current <= largest) return content()
    CompositionLocalProvider(
        LocalDensity provides Density(LocalDensity.current.density, fontScale = largest.scale),
        LocalDynamicTypeSize provides largest,
        content = content,
    )
}

/** Points of `.body` at the default size. */
internal const val BODY_SIZE = 17f
