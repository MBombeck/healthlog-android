package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MoodPattern
import dev.healthlog.android.screens.shared.weekdaySymbols
import dev.healthlog.android.util.localized
import java.util.Locale

/** What the server found in the entries, in the words of this app. Without a pattern there is no card that says so. */
@Composable
fun MoodPatternSection(patterns: List<MoodPattern>) {
    val cards = MoodPatternPresentation.cards(patterns)
    if (cards.isEmpty()) return
    MoodSectionGap {
        Column(Modifier.fillMaxWidth().testTag("mood.patterns")) {
            HLSectionHeader(localizedString("mood.patterns.title"), rank = HLSectionRank.area)
            HLCard { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) { for (card in cards) key(card.id) { PatternRow(card) } } }
        }
    }
}

@Composable
private fun PatternRow(card: MoodPatternPresentation.Card) = Column(
    Modifier.fillMaxWidth().testTag("mood.pattern.${card.id}").clearAndSetSemantics {
        contentDescription = card.category
        stateDescription = card.accessibilityValue
    },
    Arrangement.spacedBy(HLSpace.xs),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Box(Modifier.width(20.dp), Alignment.Center) { Image(card.icon, font = HLTextRole.factLabel.font, foregroundStyle = HLTextRole.factLabel.color) }
        // The name first, whole; at the largest sizes the badge breaks instead.
        HLCardLabel(card.category)
        Spacer(Modifier.weight(1f))
        HLBadge(card.chip)
    }
    Text(card.sentence, font = Font.hlBody, foregroundStyle = HLText.primary)
}

internal object MoodPatternPresentation {
    data class Card(
        val id: String,
        val category: String,
        val icon: String,
        val sentence: String,
        /** "8 and 22 days": what the comparison rests on. */
        val basedOn: String,
        /** Null for a word this app does not know. */
        val strength: String?,
    ) {
        val chip: String get() = listOfNotNull(strength, basedOn).joinToString(", ")
        val accessibilityValue: String get() = "$sentence $chip"
    }

    fun cards(`for`: List<MoodPattern>, locale: Locale = Locale.getDefault()): List<Card> = `for`.mapNotNull { card(it, locale) }

    /** Null for what this app has no sentence for. */
    fun card(`for`: MoodPattern, locale: Locale = Locale.getDefault()): Card? {
        val sentence = sentence(`for`, locale) ?: return null
        val (category, icon) = look(`for`.kind) ?: return null
        val size = `for`.sampleSize
        return Card(`for`.id, category, icon, sentence, localized("mood.patterns.days %lld %lld", size.subject, size.comparison), strengthLabel(`for`.strength))
    }

    fun sentence(`for`: MoodPattern, locale: Locale = Locale.getDefault()): String? {
        val subject = format(`for`.values.subject, locale)
        val comparison = format(`for`.values.comparison, locale)
        val higher = when (`for`.direction) {
            MoodPattern.Direction.higher -> true
            MoodPattern.Direction.lower -> false
            MoodPattern.Direction.none, MoodPattern.Direction.unknown -> return null
        }
        return when (`for`.kind) {
            MoodPattern.Kind.previousDay ->
                localized(if (higher) "mood.patterns.previousDayHigher %@ %@" else "mood.patterns.previousDayLower %@ %@", subject, comparison)
            MoodPattern.Kind.weekend -> localized(if (higher) "mood.patterns.weekendHigher %@ %@" else "mood.patterns.weekendLower %@ %@", subject, comparison)
            MoodPattern.Kind.bestWeekday -> {
                // A weekday that is only lower is no best one.
                val weekday = weekdayName(`for`.values.weekday, locale)
                if (!higher || weekday == null) null else localized("mood.patterns.bestWeekday %@ %@ %@", weekday, subject, comparison)
            }
            MoodPattern.Kind.notes -> localized(if (higher) "mood.patterns.notesHigher %@ %@" else "mood.patterns.notesLower %@ %@", subject, comparison)
            MoodPattern.Kind.delayedTag -> tagName(`for`.values)?.let {
                localized(if (higher) "mood.patterns.delayedTagHigher %@ %@ %@" else "mood.patterns.delayedTagLower %@ %@ %@", it, subject, comparison)
            }
            MoodPattern.Kind.multipleEntries ->
                localized(if (higher) "mood.patterns.multipleEntriesHigher %@ %@" else "mood.patterns.multipleEntriesLower %@ %@", subject, comparison)
            MoodPattern.Kind.unknown -> null
        }
    }

    private fun look(`for`: MoodPattern.Kind): Pair<String, String>? = when (`for`) {
        MoodPattern.Kind.previousDay -> localized("Day to day") to "repeat"
        MoodPattern.Kind.weekend -> localized("Weekends") to "calendar"
        MoodPattern.Kind.bestWeekday -> localized("Weekdays") to "sun.max"
        MoodPattern.Kind.notes -> localized("Notes") to "square.and.pencil"
        MoodPattern.Kind.delayedTag -> localized("Next day") to "arrow.right"
        MoodPattern.Kind.multipleEntries -> localized("Check-ins") to "number"
        MoodPattern.Kind.unknown -> null
    }

    fun strengthLabel(strength: MoodPattern.Strength): String? = when (strength) {
        MoodPattern.Strength.strong -> localized("mood.patterns.strength.strong")
        MoodPattern.Strength.moderate -> localized("mood.patterns.strength.moderate")
        MoodPattern.Strength.weak -> localized("mood.patterns.strength.weak")
        MoodPattern.Strength.unknown -> null
    }

    /** The server counts from Monday as 0. */
    fun weekdayName(index: Int?, locale: Locale): String? =
        if (index == null || index !in 0..6) null else weekdaySymbols("cccc", locale)[(index + 1) % 7]

    /** The label in the language of the account, else the key. */
    private fun tagName(values: MoodPattern.Values): String? = listOf(values.tagLabel, values.tagKey).firstNotNullOfOrNull { it?.trim()?.ifEmpty { null } }

    private fun format(value: Double, locale: Locale): String = HLValueFormat.number(value, fractionDigits = 1..1, locale = locale)
}

// omitted: recentSectionIndex: the order of the sections is a list here
