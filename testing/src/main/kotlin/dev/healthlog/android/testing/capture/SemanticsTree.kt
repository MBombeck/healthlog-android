package dev.healthlog.android.testing.capture

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.roundToInt
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** What the picture alone does not show. Written as JSON next to each capture. */
@Serializable
data class CapturedScreen(
    val name: String,
    val variant: CaptureVariant,
    val moment: String,
    val zone: String,
    val width: Int,
    val height: Int,
    val fontScale: Float,
    /** What a screen reader finds, in its order. The counterpart of the iOS accessibility tree. */
    val elements: List<CapturedElement>,
    /** Every single text, also those a parent speaks for. For frames and line counts. */
    val texts: List<CapturedText>,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CapturedElement(
    /** `testTag`, the iOS `accessibilityIdentifier`. */
    val id: String? = null,
    val role: String,
    val label: String? = null,
    val value: String? = null,
    val frame: Frame,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val enabled: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val actionable: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val selected: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val heading: Boolean = false,
    /** False when it lies outside the window, for example further down a scrolling page. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val visible: Boolean = true,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val actions: List<String> = emptyList(),
)

/** [size] in sp, [weight] and [color] are what the text was laid out with, for port/expected.py. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CapturedText(
    val text: String,
    val frame: Frame,
    val lines: Int,
    /** A part of it is not shown: it ends in dots or runs out of its frame. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val cut: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val size: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val weight: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val color: String? = null,
)

/** In dp from the top left corner of the screen, to a tenth. */
@Serializable
data class Frame(val x: Double, val y: Double, val width: Double, val height: Double)

/** Elements below merged [roots], without containers that say nothing. A list keeps a row it no longer shows for a while, and that one stands nowhere. */
fun elements(roots: List<SemanticsNode>, density: Float): List<CapturedElement> = roots.flatMap { it.subtree() }
    .filter { it.layoutInfo.isPlaced }
    .filterNot { it[SemanticsProperties.HideFromAccessibility] != null }
    .map { element(it, density) }
    .filter { it.id != null || it.label != null || it.value != null || it.actionable || it.role == "progressIndicator" }

/** Texts below unmerged [roots]. A form that was measured and left out, see `ViewThatFits`, stands nowhere. */
fun texts(roots: List<SemanticsNode>, density: Float): List<CapturedText> = roots.flatMap { it.subtree() }.filter { it.layoutInfo.isPlaced }.mapNotNull { node ->
    val text = node[SemanticsProperties.EditableText]?.text ?: node[SemanticsProperties.Text]?.joinToString { it.text }
    text?.let { words ->
        val layouts = node.layouts()
        val style = layouts.firstOrNull()?.layoutInput?.style
        CapturedText(
            words, node.frame(density), layouts.sumOf { it.lineCount },
            cut = layouts.any { it.hasVisualOverflow || (0 until it.lineCount).any(it::isLineEllipsized) },
            size = style?.fontSize?.takeIf { it.isSp }?.value?.toDouble(),
            weight = style?.fontWeight?.weight,
            color = style?.color?.takeIf { it.isSpecified }?.let { "%08X".format(it.toArgb()) },
        )
    }
}

private fun element(node: SemanticsNode, density: Float): CapturedElement {
    val spoken = node[SemanticsProperties.ContentDescription]?.joinToString().orEmpty()
    val written = node[SemanticsProperties.Text]?.joinToString { it.text }.orEmpty()
    return CapturedElement(
        id = node[SemanticsProperties.TestTag],
        role = node.roleName(),
        label = spoken.ifEmpty { written }.ifEmpty { null },
        value = node.value(),
        frame = node.frame(density),
        enabled = node[SemanticsProperties.Disabled] == null,
        actionable = SemanticsActions.OnClick in node.config || SemanticsActions.SetText in node.config ||
            SemanticsActions.SetProgress in node.config,
        selected = node[SemanticsProperties.Selected] == true,
        heading = node[SemanticsProperties.Heading] != null,
        visible = !node.boundsInWindow.isEmpty,
        actions = node[SemanticsActions.CustomActions].orEmpty().map { it.label },
    )
}

private operator fun <T> SemanticsNode.get(key: SemanticsPropertyKey<T>): T? = config.getOrNull(key)

private fun SemanticsNode.subtree(): List<SemanticsNode> = listOf(this) + children.flatMap { it.subtree() }

/** The names XCTest uses for its element types. */
private fun SemanticsNode.roleName(): String = when {
    SemanticsActions.SetText in config -> if (this[SemanticsProperties.Password] != null) "secureTextField" else "textField"
    this[SemanticsProperties.Role] != null -> when (val role = this[SemanticsProperties.Role].toString()) {
        "RadioButton", "Tab" -> "button"
        "DropdownList" -> "popUpButton"
        else -> role.replaceFirstChar(Char::lowercase)
    }
    SemanticsActions.SetProgress in config -> "slider"
    this[SemanticsProperties.ProgressBarRangeInfo] != null -> "progressIndicator"
    SemanticsActions.OnClick in config -> "button"
    this[SemanticsProperties.Text] != null -> "staticText"
    else -> "other"
}

private fun SemanticsNode.value(): String? = this[SemanticsProperties.StateDescription]
    ?: this[SemanticsProperties.EditableText]?.text
    ?: when (this[SemanticsProperties.ToggleableState]) {
        ToggleableState.On -> "1"
        ToggleableState.Off -> "0"
        ToggleableState.Indeterminate -> "2"
        null -> null
    }
    ?: this[SemanticsProperties.ProgressBarRangeInfo]?.takeIf { it != ProgressBarRangeInfo.Indeterminate }?.current?.toString()

private fun SemanticsNode.layouts(): List<TextLayoutResult> =
    mutableListOf<TextLayoutResult>().also { this[SemanticsActions.GetTextLayoutResult]?.action?.invoke(it) }

private fun SemanticsNode.frame(density: Float): Frame {
    fun dp(pixels: Float) = (pixels / density * 10).roundToInt() / 10.0
    val origin: Offset = positionOnScreen
    return Frame(dp(origin.x), dp(origin.y), dp(size.width.toFloat()), dp(size.height.toFloat()))
}
