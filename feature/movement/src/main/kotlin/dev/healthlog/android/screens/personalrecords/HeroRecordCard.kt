package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Capsule
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLShadow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.HLValueSize
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlBounces
import dev.healthlog.android.designsystem.hlShadow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.descriptor
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.util.CalendarDate
import java.time.Instant

/** The record at the top: the figure large on a gradient, with a trophy as its watermark. */
@Composable
fun HeroRecordCard(record: PersonalRecord, units: UnitPreferences, modifier: Modifier = Modifier) {
    val tint = HLText.primary
    val ink = HLColor.recordHeroInk
    val scrim = HLColor.recordHeroScrim
    val shape = RoundedRectangle(HLRadius.xl)
    val value = HeroRecordCard.number(record.base.displayValue(units))
    val unit = record.base.displayUnit(units)
    val spoken = localizedString(
        "records.hero.a11y %@ %@ %@ %@", MetricTypeLocalisation.label(forType = record.base.metricType), value, unit, HLDateFormat.date(record.base.achievedAt, style = HLDateFormat.Style.long),
    )
    Box(
        modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = spoken
                heading()
            }
            .hlShadow(HLShadow.card, shape)
            .clip(shape)
            .drawBehind {
                drawRect(HeroRecordCard.gradient(tint, 0.35f, scrim.copy(alpha = 0.85f), size))
                drawRect(Brush.radialGradient(listOf(ink.copy(alpha = 0.18f), ink.copy(alpha = 0f)), center = Offset(size.width, 0f), radius = 220.dp.toPx()))
            },
    ) {
        TrophyWatermark(ink, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().heightIn(min = 280.dp).padding(HLSpace.xl), Arrangement.spacedBy(HLSpace.md)) {
            Image(record.glyphName, Modifier.hlBounces(), Font.hlIcon(HLIconSize.cover), foregroundStyle = ink)
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Text(value, font = HLValueSize.hero.numberFont.monospacedDigit(), foregroundStyle = ink, lineLimit = 1, minimumScaleFactor = 0.75f)
                Text(unit, font = HLValueSize.hero.unitFont, foregroundStyle = ink.opacity(0.8))
            }
            Spacer(Modifier.weight(1f))
            Footer(record, ink)
        }
    }
}

@Composable
private fun Footer(record: PersonalRecord, ink: Color) {
    val parts: @Composable () -> Unit = {
        HeroRecordCard.badgeText(record.base.metricSlot)?.let {
            Text(it, HLTextRole.tileLabel, Modifier.background(ink.opacity(0.18), Capsule).padding(horizontal = HLSpace.sm, vertical = HLSpace.xxs), status = ink)
        }
        Text(localizedString("records.hero.since %@", HLDateFormat.dayMonth(HeroRecordCard.sinceDate(record.base))), font = Font.hlCaption, foregroundStyle = ink.opacity(0.85))
    }
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) { parts() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) { parts() }
    }
}

@Composable
private fun TrophyWatermark(ink: Color, modifier: Modifier) = Box(modifier, Alignment.BottomEnd) {
    Image(
        "trophy.fill",
        Modifier
            .offset(70.dp, 90.dp)
            .rotate(-12f)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.linearGradient(listOf(ink.copy(alpha = 0.14f), ink.copy(alpha = 0.05f)), Offset.Zero, Offset(size.width, size.height)), blendMode = BlendMode.SrcIn)
            },
        Font.system(240.dp, Font.Weight.bold),
        Color.White,
    )
}

object HeroRecordCard {
    /** From the top left to the bottom right, as the card and the picture that is shared have it. */
    internal fun gradient(tint: Color, middle: Float, end: Color, size: Size): Brush =
        Brush.linearGradient(0f to tint, 0.55f to tint.copy(alpha = middle), 1f to end, start = Offset.Zero, end = Offset(size.width, size.height))

    internal fun number(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..1)

    /** Without the note in brackets at its end: "Longest streak (days)" reads "Longest streak". */
    fun badgeText(slot: String?): String? {
        val text = slot?.trim().orEmpty()
        val open = text.lastIndexOf('(')
        return (if (text.endsWith(")") && open > 0) text.take(open).trim() else text).ifEmpty { null }
    }

    /** A streak stands since its first day. */
    fun sinceDate(of: PersonalRecordDTO): Instant = streakStart(of.externalId) ?: of.achievedAt

    /** "streak:2026-10-01..2026-10-14" */
    fun streakStart(key: String?): Instant? {
        if (key == null || !key.startsWith("streak:")) return null
        return CalendarDate.localDay(key.removePrefix("streak:").substringBefore(".."))
    }
}

/** The sign of the measure, a rosette for one this app does not know. */
internal val PersonalRecord.glyphName: String
    get() = kind?.descriptor?.sfSymbol ?: "rosette"

// inlined: kindGlyph, hasAppeared, symbolEffect: hlBounces, in the card
// inlined: backgroundGradient, content, formattedValue, unitLabel, achievedAtLabel, numberFormatter: in the card
// omitted: numericText: digits that roll; a record does not change while it is looked at
