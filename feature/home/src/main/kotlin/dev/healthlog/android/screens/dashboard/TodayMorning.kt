package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLAdaptiveGrid
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLHomeCardStack
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.DailyPriorityItem
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.screens.insights.WellnessScorePresentation
import dev.healthlog.android.stores.MedicationDigestFilter
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.localized
import kotlinx.coroutines.flow.takeWhile

/** The rules of the morning read: the sentence, the cards of the server in its order, and "To do today" from the rows of the digest. */
object TodayMorningPresentation {
    /** The facts the morning keeps: the medications, then the cycle. The sentence and the cards say the others. */
    fun toDoFacts(digest: DailyDigest): List<DailyDigest.TodayFact> {
        val facts = TodayHeroFacts.facts(digest)
        return facts.filter(MedicationDigestFilter::isMedicationFact) + facts.filter { it.kind == "cycle" }
    }

    /** A fact as a row: its name over its value. */
    data class ToDoRow(val title: String, val detail: String?, val isMedications: Boolean = false)

    sealed interface ToDoEntry {
        data class Fact(val row: ToDoRow) : ToDoEntry

        /** A row of the digest as it came. */
        data class Hint(val item: DailyPriorityItem) : ToDoEntry

        /** What the identity is built from. Two rows without a key can share kind and link, [ids] makes them two. */
        val baseID: String
            get() = when (this) {
                is Fact -> "fact:${row.title}"
                is Hint -> if (item.itemKey.isNullOrEmpty()) "hint:${item.kind}:${item.actions.firstOrNull()?.href.orEmpty()}" else "key:${item.itemKey}"
            }

        val title: String
            get() = when (this) {
                is Fact -> row.title
                is Hint -> item.title
            }

        /** The value of a fact, the text of a hint. */
        val meta: String?
            get() = when (this) {
                is Fact -> row.detail
                is Hint -> item.body
            }
    }

    /** The raw kind of a hint, for the routes that ask for it. */
    fun railKind(`for`: ToDoEntry): String = (`for` as? ToDoEntry.Hint)?.item?.kind.orEmpty()

    fun ids(entries: List<ToDoEntry>): List<String> = uniqueIDs(entries.map { it.baseID })

    data class IdentifiedToDoEntry(val id: String, val entry: ToDoEntry)

    /** The rows that stand, named over the whole list, so folding never renames one. */
    fun identifiedToDoEntries(entries: List<ToDoEntry>, expanded: Boolean): List<IdentifiedToDoEntry> =
        shown(ids(entries).zip(entries) { id, entry -> IdentifiedToDoEntry(id, entry) }, expanded)

    /** The first keeps its base, the nth of the same gets `#n`. */
    fun uniqueIDs(bases: List<String>): List<String> {
        val seen = mutableMapOf<String, Int>()
        return bases.map { base ->
            val count = (seen[base] ?: 0) + 1
            seen[base] = count
            if (count == 1) base else "$base#$count"
        }
    }

    /** The medications say their next dose; without one the words of the server stand. */
    fun toDoEntries(
        digest: DailyDigest,
        medicationState: MedicationTodayState = MedicationTodayState.Unknown,
        medicationLine: TodayMedicationLine = TodayMedicationLine.None,
    ): List<ToDoEntry> {
        val facts = toDoFacts(digest).map { fact ->
            val isMedications = MedicationDigestFilter.isMedicationFact(fact)
            val line = if (isMedications) medicationLine.text() else null
            ToDoEntry.Fact(ToDoRow(fact.label, line ?: TodayHeroFacts.displayValue(fact, medicationState), isMedications))
        }
        return facts + MedicationDigestFilter.visible(digest.rail, state = medicationState).map { ToDoEntry.Hint(it) }
    }

    const val toDoVisibleRows = 3

    fun shownToDoEntries(entries: List<ToDoEntry>, expanded: Boolean): List<ToDoEntry> = shown(entries, expanded)

    private fun <Item> shown(rows: List<Item>, expanded: Boolean): List<Item> = if (expanded) rows else rows.take(toDoVisibleRows)

    fun toDoFolds(entries: List<ToDoEntry>): Boolean = entries.size > toDoVisibleRows

    fun toDoTitle(morning: DailyMorning): String = morning.toDo?.title ?: localized("daily.morning.toDo")

    fun leadLayout(hasScore: Boolean, stacked: Boolean): TodayHeroReadLayout = TodayHeroReadLayout.resolve(hasScore, hasLeftContent = true, stacked = stacked)

    // MARK: Cards

    /** The name of the server where it sent one. A ring is else named after its score, so its number never stands without what it counts. */
    fun title(`for`: DailyMorning.Card): String = `for`.heading?.title ?: when {
        `for`.kindToken == DailyMorning.Card.Kind.night -> localized("Last night")
        `for`.ring != null -> InsightsDerivedCopy.title(`for` = "READINESS")
        else -> localized("daily.morning.differentToday")
    }

    fun ringMetric(`for`: DailyMorning.Card): String = if (`for`.kindToken == DailyMorning.Card.Kind.night) "SLEEP_SCORE" else "READINESS"

    /** The number of a fresh score, else the dash: never a number from older readings. */
    fun ringValueText(ring: DailyMorning.Ring): String = ring.shownScore?.toString() ?: HLScoreRingTone.trackOnlyMark

    fun ringFraction(ring: DailyMorning.Ring): Double = ((ring.shownScore ?: 0) / 100.0).coerceIn(0.0, 1.0)

    /** The band of the server on a fresh score, the bare track for one of an earlier day, neutral without a band. */
    fun ringTone(ring: DailyMorning.Ring): HLScoreRingTone =
        HLScoreRingTone.resolve(serverBand = ring.shownBand, hasValue = ring.shownScore != null || !ring.fresh, isFromToday = ring.fresh)

    /** The lines of the server. Without one the day an old score rests on, so an empty ring is never left unexplained. */
    fun lines(`for`: DailyMorning.Card, calendar: Calendar = Calendar.current, language: AppLanguage = AppLanguage.current): List<String> {
        val lines = `for`.lines.map { it.text }.filter { it.isNotEmpty() }
        if (lines.isNotEmpty()) return lines
        val day = `for`.ring?.takeIf { !it.fresh }?.asOfDay?.let { WellnessScorePresentation.shortDayText(it, calendar, language) } ?: return lines
        return listOf(localized("insights.score.valuesFrom %@", day))
    }

    /** The score of a device on its own scale, "84 of 100" or "4 of 6". Without a colour: its limits are not ours. */
    fun sourceValueText(value: DailyMorning.SourceValue, language: AppLanguage = AppLanguage.current): String {
        val number = { it: Double -> LocaleFormats.current.number(it, 0, 1, language.formattingLocale) }
        return localized("daily.morning.sourceValue %@ %@", number(value.value), number(value.scaleMax))
    }

    /** The name of the score with its number, or the name alone. */
    fun ringAccessibilityLabel(`for`: DailyMorning.Card): String? {
        val ring = `for`.ring ?: return null
        val name = InsightsDerivedCopy.title(`for` = ringMetric(`for`))
        return ring.shownScore?.let { localized("%@ %@ of 100", name, it.toString()) } ?: name
    }

    /** The whole card in the order it stands. */
    fun accessibilityLabel(`for`: DailyMorning.Card): String {
        val parts = mutableListOf(title(`for`))
        val label = ringAccessibilityLabel(`for`)
        if (label != null && `for`.ring != null) {
            val spoken = HLScoreRingLockup.spokenLabel(label, tone = ringTone(`for`.ring!!), isLoad = false, detail = null)
            // A ring without a number is already named by the title: the name is said once.
            if (label == parts[0]) parts[0] = spoken else parts += spoken
        }
        parts += lines(`for`)
        parts += `for`.sourceValues.map { "${it.label}, ${sourceValueText(it)}" }
        return parts.joinToString(". ")
    }

    /** Where a link of the server leads in the app. The pages of the scores have their place on the overview; a path without a page here opens nothing. */
    fun route(href: String): TodayHeroActionRoute {
        val path = href.takeWhile { it != '?' && it != '#' }
        if (path != "/insights" && !path.startsWith("/insights/")) return TodayHeroActionRoute.None
        if (path.startsWith("/insights/scores/")) return TodayHeroActionRoute.InsightsOverview
        return TodayHeroActionRoute.insightsSlug(from = path)?.let { TodayHeroActionRoute.Insights(it) } ?: TodayHeroActionRoute.InsightsOverview
    }

    /** The narrowest a card gets beside another. */
    val cardMinimumWidth: Dp = (HLLayout.todayTilesFirstMinimum - HLLayout.cardGap) / 2
}

/** The sentence of the morning in the card of the hero, with the ring of the health score beside it. */
@Composable
fun TodayMorningLeadCard(
    lead: DailyMorning.Lead,
    digest: DailyDigest,
    onRingTap: () -> Unit,
    modifier: Modifier = Modifier,
    onLeadTap: () -> Unit = {},
) {
    val typeSize = LocalDynamicTypeSize.current
    val hasScore = TodayHeroCard.availableScore(digest) != null
    val sentence = @Composable { place: Modifier ->
        TodayLeadSentence(lead.text, TodayLayout.leadLineLimit(typeSize.isAccessibilitySize), onLeadTap, place, "dashboard.morning.lead")
    }
    val row = @Composable {
        when (TodayMorningPresentation.leadLayout(hasScore, stacked = TodayLayout.stacksRead(typeSize))) {
            // The sentence starts right under the heading, not at the middle of the ring.
            TodayHeroReadLayout.columnBesideRing -> Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                sentence(Modifier.weight(1f))
                Box(Modifier.width(TodayHeroCard.ringColumnWidth), Alignment.Center) { TodayHeroScoreRing(digest, onRingTap) }
            }
            TodayHeroReadLayout.columnAboveRing -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                sentence(Modifier)
                Box(Modifier.fillMaxWidth(), Alignment.Center) { TodayHeroScoreRing(digest, onRingTap) }
            }
            else -> sentence(Modifier)
        }
    }
    HLCard(modifier = modifier) {
        Box(Modifier.widthIn(max = TodayLayout.heroReadMaximumWidth)) {
            // Every card of the morning opens with its heading, this one with the score it carries.
            if (hasScore) HLHomeCardStack(TodayHeroCopy.scoreLabel) { row() } else row()
        }
    }
}

/** The cards of the morning in the order of the server, beside each other where the page holds two. */
@Composable
fun TodayMorningCards(cards: List<DailyMorning.Card>, onOpen: (TodayMorningTarget) -> Unit, modifier: Modifier = Modifier) {
    if (cards.isEmpty()) return
    HLAdaptiveGrid(
        minimumTileWidth = TodayMorningPresentation.cardMinimumWidth,
        maximumColumns = HLAdaptiveGrid.maximumColumns(2, LocalDynamicTypeSize.current),
        modifier = modifier.testTag("dashboard.morning.cards"),
        maximumTileWidth = null,
        spacing = HLLayout.cardGap,
    ) { for (card in cards) TodayMorningCard(card, onOpen) }
}

/** One card: its heading, the lines and the scores of a device at the left, the ring at the right. A line with a page of its own is offered to the screen reader as an action. */
@Composable
fun TodayMorningCard(card: DailyMorning.Card, onOpen: (TodayMorningTarget) -> Unit, modifier: Modifier = Modifier) {
    val target = TodayMorningPresentation.target(`for` = card)
    val spoken = TodayMorningPresentation.accessibilityLabel(`for` = card)
    val hint = TodayMorningPresentation.accessibilityHint(`for` = target)
    val linked = card.lines.filter { TodayMorningPresentation.target(`for` = it) != TodayMorningTarget.None }
    val whole = modifier.clearAndSetSemantics {
        contentDescription = spoken
        testTag = "dashboard.morning.card.${card.kind}"
        if (target != TodayMorningTarget.None) {
            role = Role.Button
            onClick(label = hint) { onOpen(target); true }
        }
        if (linked.isNotEmpty()) {
            customActions = linked.map { line -> CustomAccessibilityAction(line.text) { onOpen(TodayMorningPresentation.target(`for` = line)); true } }
        }
    }
    val face = @Composable { place: Modifier ->
        HLCard(modifier = place) { HLHomeCardStack(TodayMorningPresentation.title(`for` = card)) { MorningCardRead(card, onOpen) } }
    }
    if (target == TodayMorningTarget.None) {
        face(whole)
    } else {
        Button({ onOpen(target) }, whole, style = hlPressable(HLPressableButtonStyle.Hover.lift), containsChildren = true) { face(Modifier) }
    }
}

@Composable
private fun MorningCardRead(card: DailyMorning.Card, onOpen: (TodayMorningTarget) -> Unit) {
    val lines = TodayMorningPresentation.lines(`for` = card)
    val column = @Composable { place: Modifier ->
        Column(place, verticalArrangement = Arrangement.spacedBy(TodayHeroFacts.pairSpacing)) {
            if (lines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    for (text in lines) {
                        val target = card.lines.firstOrNull { it.text == text }?.let { TodayMorningPresentation.target(`for` = it) } ?: TodayMorningTarget.None
                        if (target == TodayMorningTarget.None) {
                            Text(text, HLTextRole.prose)
                        } else {
                            Button({ onOpen(target) }, style = hlPressable()) { Text(text, HLTextRole.prose, Modifier.fillMaxWidth()) }
                        }
                    }
                }
            }
            for (value in card.sourceValues) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text(value.label, HLTextRole.rowSubtitle)
                    Text(TodayMorningPresentation.sourceValueText(value), HLTextRole.rowValue)
                }
            }
        }
    }
    val ring = @Composable { place: Modifier ->
        Box(place, Alignment.Center) {
            card.ring?.let {
                HLScoreRingLockup(
                    TodayMorningPresentation.ringFraction(it), TodayMorningPresentation.ringValueText(it), TodayMorningPresentation.ringTone(it),
                    diameter = TodayHeroCard.ringDiameter, accessibilityLabel = TodayMorningPresentation.ringAccessibilityLabel(`for` = card).orEmpty(),
                )
            }
        }
    }
    when (
        TodayHeroReadLayout.resolve(
            hasScore = card.ring != null, hasLeftContent = lines.isNotEmpty() || card.sourceValues.isNotEmpty(),
            stacked = TodayLayout.stacksRead(LocalDynamicTypeSize.current),
        )
    ) {
        TodayHeroReadLayout.columnBesideRing -> Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
            column(Modifier.weight(1f))
            ring(Modifier.width(TodayHeroCard.ringColumnWidth))
        }
        TodayHeroReadLayout.columnAboveRing -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
            column(Modifier.fillMaxWidth())
            ring(Modifier.fillMaxWidth())
        }
        TodayHeroReadLayout.ringCentred -> ring(Modifier.fillMaxWidth())
        TodayHeroReadLayout.columnFullWidth -> column(Modifier.fillMaxWidth())
        TodayHeroReadLayout.none -> Unit
    }
}
// inlined: accessibilityHint(for card): accessibilityHint(for:) of its target
// inlined: grid: TodayMorningCards
// inlined: face, readRow, column, lineView, ring, linkedLines, sentence: inside the cards
// omitted: isShortWindow: the folded iPhone Duo and the windows of the iPad
