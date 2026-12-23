package dev.healthlog.android.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Swift's `.rounded()`: halves go away from zero. `kotlin.math.round` sends
 * them to the even neighbour, `roundToInt()` and `Math.round` send them up.
 */
fun Double.rounded(): Double {
    if (isNaN() || isInfinite()) return this
    return BigDecimal(this).setScale(0, RoundingMode.HALF_UP).toDouble().withSign(this)
}

/**
 * What Swift prints for `"\(double)"`. Kotlin switches to an exponent from ten
 * million on, Swift only beyond 2^53: 1780000000 is "1780000000.0" there and
 * "1.78E9" here. Matters wherever a number ends up in an id or a key.
 */
fun Double.swiftDescription(): String {
    val magnitude = kotlin.math.abs(this)
    if (isNaN()) return "nan"
    if (isInfinite()) return if (this > 0) "inf" else "-inf"
    if (this == 0.0) return if (1 / this < 0) "-0.0" else "0.0"
    if (magnitude < 1e-4 || magnitude > 9_007_199_254_740_992.0) {
        val (digits, exponent) = toString().split('E')
        val sign = if (exponent.startsWith('-')) "-" else "+"
        return "${digits.removeSuffix(".0")}e$sign${exponent.removePrefix("-").padStart(2, '0')}"
    }
    val plain = BigDecimal(toString()).stripTrailingZeros().toPlainString()
    return if ('.' in plain) plain else "$plain.0"
}

private fun Double.withSign(of: Double): Double = if (this == 0.0 && 1 / of < 0) -0.0 else this
