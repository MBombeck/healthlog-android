package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.stores.MedicationDigestFilter
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.util.localized

/** How the row under the sentence of the day is laid out. */
enum class TodayHeroReadLayout {
    /** The facts beside the ring, both on one centre. */
    columnBesideRing,

    /** Large text: the facts, and the ring centred under them. */
    columnAboveRing,

    /** A score with nothing beside it. */
    ringCentred,

    /** No score: the facts take the card. */
    columnFullWidth,
    none,
    ;

    /** Two columns only where the facts have the card to themselves. */
    fun factColumns(factCount: Int, stacked: Boolean): Int = if (this == columnFullWidth && factCount >= 2 && !stacked) 2 else 1

    companion object {
        fun resolve(hasScore: Boolean, hasLeftContent: Boolean, stacked: Boolean): TodayHeroReadLayout = when {
            !hasScore -> if (hasLeftContent) columnFullWidth else none
            !hasLeftContent -> ringCentred
            else -> if (stacked) columnAboveRing else columnBesideRing
        }

        /** From here on a value on one line no longer fits beside the ring. */
        fun stacks(size: DynamicTypeSize): Boolean = size >= DynamicTypeSize.xxLarge
    }
}

object TodayHeroFacts {
    /** One gap between all pairs. */
    val pairSpacing: Dp = HLSpace.md

    /** How far a long value may shrink to stay on its line. */
    const val valueMinimumScale = 0.8f

    /** A fifth would outgrow the ring. */
    const val maxFacts = 4

    fun facts(digest: DailyDigest): List<DailyDigest.TodayFact> = digest.today.take(maxFacts)

    /** The value as shown. The sleep comes as "duration, comparison", and the hero shows the duration. A decimal comma has no space after it. */
    fun displayValue(fact: DailyDigest.TodayFact, medicationState: MedicationTodayState = MedicationTodayState.Unknown): String = when {
        MedicationDigestFilter.isMedicationFact(fact) -> MedicationDigestFilter.factValue(server = fact.value, state = medicationState)
        fact.kind == "sleep" -> fact.value.substringBefore(", ")
        else -> fact.value
    }

    /** Whether the left side has anything to carry. Without a ring the footnotes stand there. */
    fun hasContent(digest: DailyDigest): Boolean = digest.today.isNotEmpty() || (digest.score == null && footnotes(digest).isNotEmpty())

    /** Rest mode and the steady weeks, each only when the server said so. */
    fun footnotes(digest: DailyDigest): List<String> = buildList {
        digest.restMode?.takeIf { it.day > 0 }?.let { add(localized("today.restMode.day %lld", it.day)) }
        val weeks = digest.score?.steadyWeeks ?: 0
        if (weeks > 0) add(localized(if (digest.score?.steadyAtLeast == true) "today.hero.steadyAtLeast %lld" else "today.hero.steady %lld", weeks))
    }
}

/** Up to four pairs of the same build beside the ring: the name over a value on one line. */
@Composable
fun TodayHeroFacts(
    digest: DailyDigest,
    modifier: Modifier = Modifier,
    columns: Int = 1,
    /** At the accessibility sizes a value wraps instead of shrinking away. */
    wrapsValues: Boolean = false,
    medicationState: MedicationTodayState = MedicationTodayState.Unknown,
) {
    val facts = TodayHeroFacts.facts(digest)
    if (facts.isEmpty()) return
    Column(modifier.testTag("today.hero.facts"), verticalArrangement = Arrangement.spacedBy(TodayHeroFacts.pairSpacing)) {
        for (row in facts.chunked(columns)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                for (fact in row) FactPair(fact, wrapsValues, medicationState, Modifier.weight(1f))
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FactPair(fact: DailyDigest.TodayFact, wraps: Boolean, medicationState: MedicationTodayState, modifier: Modifier) = Column(
    modifier.semantics(mergeDescendants = true) {},
    verticalArrangement = Arrangement.spacedBy(HLSpace.xxs),
) {
    val scale = if (wraps) 1f else TodayHeroFacts.valueMinimumScale
    val lines = if (wraps) null else 1
    Text(fact.label, HLTextRole.rowSubtitle, Modifier.redactable(), lineLimit = lines, minimumScaleFactor = scale)
    Text(TodayHeroFacts.displayValue(fact, medicationState), HLTextRole.rowValue, Modifier.redactable(), lineLimit = lines, minimumScaleFactor = scale)
}

/** One line of a footnote. */
@Composable
fun TodayHeroFootnote(text: String, modifier: Modifier = Modifier, alignment: TextAlign = TextAlign.Center) =
    Text(text, HLTextRole.rowSubtitle, modifier, multilineTextAlignment = alignment)
// omitted: shownFacts: the morning keeps its facts as rows of "To do today", nothing hands over others
