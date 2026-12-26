package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MoodConfidence
import dev.healthlog.android.models.MoodCustomTagLabel
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCatalogL10n
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.TagInfluenceRow
import dev.healthlog.android.util.localized

/** What a tag does to the mood: the days with it against the days without. */
@Composable
fun MoodInfluenceCard(structuredRows: List<TagInfluenceRow>, flatRows: List<TagInfluenceRow>, catalog: MoodTagCatalog) = RelationsCard(
    rows = structuredRows + flatRows,
    collapsedCap = 5,
    title = localizedString("Influence on your mood"),
    subtitle = localizedString("mood.influence.caption"),
    identifier = "insights.mood.influence",
    id = { it.id },
    footer = { HLSourcesLink(MedicalSourceTopic.Mood) },
) { MoodInfluenceRowView(it, resolvedLabel = MoodInfluenceRowView.label(it, catalog), resolvedSymbol = MoodTagSFSymbol.symbol(forLucide = it.icon) ?: "tag") }

/** One of the three cards about what goes with the mood: the first rows, and the others behind a link. */
@Composable
internal fun <Item> RelationsCard(
    rows: List<Item>,
    collapsedCap: Int,
    title: String,
    identifier: String,
    id: (Item) -> String,
    subtitle: String? = null,
    footer: (@Composable () -> Unit)? = null,
    row: @Composable (Item) -> Unit,
) {
    if (rows.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    HLCard(title, Modifier.testTag(identifier), subtitle = subtitle) {
        Column(Modifier.fillMaxWidth().expands(), Arrangement.spacedBy(HLSpace.md)) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
                for (item in if (expanded) rows else rows.take(collapsedCap)) key(id(item)) { row(item) }
            }
            if (rows.size > collapsedCap) MoodShowMoreLink(expanded, { expanded = it }, Modifier.testTag("$identifier.toggle"))
            footer?.invoke()
        }
    }
}

internal object MoodInfluenceRowView {
    /** A tag of the person's own keeps the name it was given. */
    fun label(row: TagInfluenceRow, catalog: MoodTagCatalog): String = MoodCustomTagLabel.resolve(row.label)
        ?: tagLabel(row.labelKey, row.tag, catalog)

    /** Without a label key it is a tag the person typed. */
    fun tagLabel(labelKey: String?, tag: String, catalog: MoodTagCatalog): String =
        labelKey?.let(MoodTagCatalogL10n::known) ?: catalog.label(forTagKey = tag) ?: labelKey?.let(ServerName::readable) ?: tag

    fun deltaString(delta: Double): String = MoodTagInsightSection.deltaString(delta)

    fun accessibilityValue(row: TagInfluenceRow, label: String): String = localized(
        "Mood %@ on days with %@, %@ without. %@ difference, based on %lld days each side. %@ confidence.",
        HLValueFormat.number(row.withAvg, fractionDigits = 1..1),
        label,
        HLValueFormat.number(row.withoutAvg, fractionDigits = 1..1),
        deltaString(row.delta),
        row.minGroupDays,
        MoodConfidencePill.label(row.confidence),
    )
}

/** The arrow and the sign say the direction, no colour does. */
@Composable
internal fun MoodInfluenceRowView(row: TagInfluenceRow, resolvedLabel: String, resolvedSymbol: String) =
    RelationRow(resolvedLabel, resolvedSymbol, MoodInfluenceRowView.accessibilityValue(row, resolvedLabel), row.confidence) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Image(
                if (row.isPositive) "arrow.up" else "arrow.down",
                font = Font.hlCaption.weight(if (row.isPositive) Font.Weight.semibold else Font.Weight.regular),
                foregroundStyle = if (row.isPositive) HLText.primary else HLText.secondary,
            )
            Text(MoodInfluenceRowView.deltaString(row.delta), font = Font.hlSubhead.weight(Font.Weight.medium).monospacedDigit(), foregroundStyle = HLText.primary)
        }
    }

/** Symbol, name, what is said about it, and how sure that is. Read as one sentence. */
@Composable
internal fun RelationRow(
    label: String,
    symbol: String,
    spoken: String,
    confidence: MoodConfidence,
    /** A second line under the name. */
    detail: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) = Row(
    Modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = label
        stateDescription = spoken
    },
    Arrangement.spacedBy(HLSpace.sm),
    if (detail == null) Alignment.CenterVertically else Alignment.Top,
) {
    HLRowGlyph(symbol)
    Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.hair)) {
        Text(label, HLTextRole.prose, lineLimit = 2, minimumScaleFactor = 0.85f)
        if (detail != null) Text(detail, HLTextRole.footnote)
    }
    trailing?.invoke()
    MoodConfidencePill(confidence)
}

internal object MoodConfidencePill {
    fun label(`for`: MoodConfidence): String = when (`for`) {
        MoodConfidence.high -> localized("High")
        MoodConfidence.medium -> localized("Medium")
        MoodConfidence.low -> localized("Low")
    }
}

/** How sure the server is of a row. */
@Composable
internal fun MoodConfidencePill(confidence: MoodConfidence) = HLBadge(MoodConfidencePill.label(confidence), form = HLBadge.Form.text)

// inlined: allRows, visibleRows, symbol: in the card
// inlined: insights.mood.influence.toggle: made from the identifier of the card
// omitted: size 22: gone in iOS 1.7.3, the symbol stands in the column of HLRowGlyph
// omitted: role factLabel 0 of 1: gone in iOS 1.7.3
