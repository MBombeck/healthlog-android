package dev.healthlog.android.designsystem

/**
 * SwiftUI's text sizes, in its order, so `>=` works as in Swift. Each carries
 * how much larger iOS sets its body text than at [large].
 *
 * Android gives a scale, not a step. The nearest step stands for it, which puts
 * 1.5 and more on the accessibility side: the layouts turn at the same point.
 * Android ends at 2.0, so the two largest steps never occur.
 */
enum class DynamicTypeSize(private val scale: Float) {
    xSmall(14f / 17),
    small(15f / 17),
    medium(16f / 17),
    large(1f),
    xLarge(19f / 17),
    xxLarge(21f / 17),
    xxxLarge(23f / 17),
    accessibility1(28f / 17),
    accessibility2(33f / 17),
    accessibility3(40f / 17),
    accessibility4(47f / 17),
    accessibility5(53f / 17),
    ;

    val isAccessibilitySize: Boolean
        get() = this >= accessibility1

    companion object {
        /** 1.5 lies exactly between two steps and goes to the larger one. */
        fun of(fontScale: Float): DynamicTypeSize = entries.reversed().minBy { (kotlin.math.abs(it.scale - fontScale) * 100).toInt() }
    }
}
