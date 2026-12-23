package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font as ResourceFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * SwiftUI's `Font`: a text style or a fixed size, with weight and face.
 *
 * The files behind it are not San Francisco but Inter and Google Sans Flex,
 * scaled to its capital height and with its line measures (port/fonts). A text
 * style follows the text size setting, a fixed size does not, as on iOS.
 */
data class Font(
    /** Points at the text size "Large". */
    val size: Float,
    val style: TextStyle? = null,
    val weight: Weight = Weight.regular,
    val design: Design = Design.standard,
    /** Digits of equal width. */
    val fixedDigits: Boolean = false,
) {
    /** Size, line distance and weight, as iOS sets them at "Large". */
    enum class TextStyle(internal val size: Float, internal val lineHeight: Float, internal val weight: Weight = Weight.regular) {
        largeTitle(34f, 41f),
        title(28f, 34f),
        title2(22f, 28f),
        title3(20f, 25f),
        headline(17f, 22f, Weight.semibold),
        subheadline(15f, 20f),
        body(17f, 22f),
        callout(16f, 21f),
        footnote(13f, 18f),
        caption(12f, 16f),
        caption2(11f, 13f),
    }

    enum class Weight(internal val font: FontWeight) {
        regular(FontWeight.Normal),
        medium(FontWeight.Medium),
        semibold(FontWeight.SemiBold),
        bold(FontWeight.Bold),
    }

    enum class Design { standard, rounded, monospaced }

    fun weight(weight: Weight): Font = copy(weight = weight)
    fun monospacedDigit(): Font = copy(fixedDigits = true)
    fun monospaced(): Font = copy(design = Design.monospaced)

    companion object {
        fun system(style: TextStyle, design: Design = Design.standard, weight: Weight = style.weight): Font =
            Font(style.size, style, weight, design)

        fun system(size: Dp, weight: Weight = Weight.regular, design: Design = Design.standard): Font = Font(size.value, null, weight, design)

        val body: Font = system(TextStyle.body)
        val largeTitle: Font = system(TextStyle.largeTitle)
        val footnote: Font = system(TextStyle.footnote)

        // The text tokens of Tokens.swift.
        val hlLargeTitle: Font = system(TextStyle.largeTitle, weight = Weight.bold)
        val hlTitle1: Font = system(TextStyle.title, weight = Weight.bold)
        val hlTitle2: Font = system(TextStyle.title2, weight = Weight.bold)
        val hlTitle3: Font = system(TextStyle.title3, weight = Weight.semibold)
        val hlHeadline: Font = system(TextStyle.headline)
        val hlBody: Font = system(TextStyle.body)
        val hlCallout: Font = system(TextStyle.callout)
        val hlSubhead: Font = system(TextStyle.subheadline)
        val hlFootnote: Font = system(TextStyle.footnote)
        val hlCaption: Font = system(TextStyle.caption)
        val hlCaption2: Font = system(TextStyle.caption2)

        /** Figures, rounded and bold, growing with the text size. */
        fun hlMetric(style: TextStyle): Font = system(style, Design.rounded, Weight.bold)

        /** The same at a fixed size, for figures inside a drawing of a fixed size. */
        fun hlMetric(size: Dp): Font = system(size, Weight.bold, Design.rounded)

        /** The size of a symbol, from [HLIconSize]. Symbols keep their size while texts grow. */
        fun hlIcon(size: Dp, weight: Weight = Weight.semibold): Font = system(size, weight)
    }
}

private object HLFontFamily {
    val text = FontFamily(
        ResourceFont(R.font.text_regular, FontWeight.Normal),
        ResourceFont(R.font.text_medium, FontWeight.Medium),
        ResourceFont(R.font.text_semibold, FontWeight.SemiBold),
        ResourceFont(R.font.text_bold, FontWeight.Bold),
    )
    val display = FontFamily(
        ResourceFont(R.font.text_display_regular, FontWeight.Normal),
        ResourceFont(R.font.text_display_medium, FontWeight.Medium),
        ResourceFont(R.font.text_display_semibold, FontWeight.SemiBold),
        ResourceFont(R.font.text_display_bold, FontWeight.Bold),
    )
    val rounded = FontFamily(ResourceFont(R.font.rounded_bold, FontWeight.Bold))
    val roundedDisplay = FontFamily(ResourceFont(R.font.rounded_display_bold, FontWeight.Bold))
}

/** From here on San Francisco switches to its display cut. */
private const val DISPLAY_SIZE = 20f

/**
 * Letter spacing that makes a text as wide as San Francisco sets it, in parts
 * of the size. Measured over 1,800 texts of the app by port/fonts/measure.swift.
 */
private object Tracking {
    private val text = mapOf(
        Font.Weight.regular to listOf(9 to 0.0561f, 11 to 0.0415f, 12 to 0.0346f, 13 to 0.0273f, 14 to 0.0219f, 15 to 0.0161f, 16 to 0.0117f, 17 to 0.0058f, 19 to -0.0098f),
        Font.Weight.medium to listOf(9 to 0.0628f, 11 to 0.0482f, 12 to 0.0413f, 13 to 0.0340f, 14 to 0.0286f, 15 to 0.0228f, 16 to 0.0184f, 17 to 0.0125f, 19 to -0.0030f),
        Font.Weight.semibold to listOf(9 to 0.0663f, 11 to 0.0516f, 12 to 0.0448f, 13 to 0.0374f, 14 to 0.0321f, 15 to 0.0262f, 16 to 0.0218f, 17 to 0.0160f, 19 to 0.0007f),
        Font.Weight.bold to listOf(9 to 0.0730f, 11 to 0.0584f, 12 to 0.0515f, 13 to 0.0442f, 14 to 0.0388f, 15 to 0.0330f, 16 to 0.0286f, 17 to 0.0227f, 19 to 0.0076f),
    )
    private val display = mapOf(
        Font.Weight.regular to listOf(20 to 0.0087f, 22 to 0.0021f, 28 to -0.0006f, 34 to -0.0030f, 44 to -0.0059f),
        Font.Weight.medium to listOf(20 to 0.0128f, 22 to 0.0068f, 28 to 0.0052f, 34 to 0.0027f, 44 to -0.0002f),
        Font.Weight.semibold to listOf(20 to 0.0134f, 22 to 0.0079f, 28 to 0.0070f, 34 to 0.0046f, 44 to 0.0017f),
        Font.Weight.bold to listOf(20 to 0.0175f, 22 to 0.0127f, 28 to 0.0128f, 34 to 0.0104f, 44 to 0.0075f),
    )
    private val rounded = listOf(11 to 0.1156f, 13 to 0.1020f, 15 to 0.0903f, 17 to 0.0790f, 19 to 0.0688f)
    private val roundedDisplay = listOf(20 to 0.0587f, 22 to 0.0562f, 28 to 0.0533f, 34 to 0.0519f, 44 to 0.0489f)
    private val roundedFixed = listOf(11 to 0.0229f, 13 to 0.0112f, 15 to 0.0014f, 17 to -0.0059f, 19 to -0.0088f)
    private val roundedFixedDisplay = listOf(20 to 0.0026f, 22 to 0.0002f, 28 to -0.0027f, 34 to -0.0042f, 44 to -0.0071f)

    fun of(design: Font.Design, weight: Font.Weight, size: Float, fixedDigits: Boolean): Float = when (design) {
        Font.Design.standard -> at(size, (if (size < DISPLAY_SIZE) text else display).getValue(weight))
        Font.Design.rounded -> at(size, if (fixedDigits) (if (size < DISPLAY_SIZE) roundedFixed else roundedFixedDisplay) else if (size < DISPLAY_SIZE) rounded else roundedDisplay)
        Font.Design.monospaced -> 0f
    }

    private fun at(size: Float, table: List<Pair<Int, Float>>): Float {
        val upper = table.indexOfFirst { it.first >= size }
        if (upper < 0) return table.last().second
        if (upper == 0) return table.first().second
        val (from, a) = table[upper - 1]
        val (to, b) = table[upper]
        return a + (b - a) * (size - from) / (to - from)
    }
}

/** The size on this screen. A fixed size stays the same whatever text size is set. */
internal val Font.fontSize: TextUnit
    @Composable @ReadOnlyComposable
    get() = if (style != null) size.sp else with(LocalDensity.current) { size.dp.toSp() }

/** [fontSize] in dp: the points the text really has. */
internal val Font.shownSize: Dp
    @Composable @ReadOnlyComposable
    get() {
        val fontSize = fontSize
        return with(LocalDensity.current) { fontSize.toDp() }
    }

/** The Compose style of a font. Text blocks of the design system use it, screens call [Text]. */
@Composable
@ReadOnlyComposable
internal fun Font.textStyle(textAlign: TextAlign = TextAlign.Unspecified): androidx.compose.ui.text.TextStyle {
    val shown = shownSize.value
    // A part of the size, so the lines of a text that shrinks to fit move together as on iOS.
    val lineHeight = style?.let { (it.lineHeight / it.size).em } ?: TextUnit.Unspecified
    return androidx.compose.ui.text.TextStyle(
        fontFamily = when (design) {
            Font.Design.standard -> if (shown < DISPLAY_SIZE) HLFontFamily.text else HLFontFamily.display
            Font.Design.rounded -> if (shown < DISPLAY_SIZE) HLFontFamily.rounded else HLFontFamily.roundedDisplay
            Font.Design.monospaced -> FontFamily.Monospace
        },
        fontWeight = weight.font,
        fontSize = fontSize,
        letterSpacing = Tracking.of(design, weight, shown, fixedDigits).em,
        fontFeatureSettings = if (fixedDigits) "tnum" else null,
        textAlign = textAlign,
        lineHeight = lineHeight,
        // iOS puts the leading of a text style between its lines and leaves it out under the last one.
        lineHeightStyle = if (lineHeight.isSpecified) LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.LastLineBottom) else null,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
}
