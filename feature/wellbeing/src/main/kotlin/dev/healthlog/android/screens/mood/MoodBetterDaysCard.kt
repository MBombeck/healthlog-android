package dev.healthlog.android.screens.mood

import androidx.compose.runtime.Composable
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.BetterDayFactor
import dev.healthlog.android.models.MoodCustomTagLabel
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCatalogL10n
import dev.healthlog.android.models.MoodTagSFSymbol
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.models.displayName
import dev.healthlog.android.util.localized

/** What goes along with the better days, in the order of the server. */
@Composable
fun MoodBetterDaysCard(factors: List<BetterDayFactor>, catalog: MoodTagCatalog) = RelationsCard(
    // The factors that have a name; the others have no row.
    rows = factors.filter { MoodBetterDayRowView.label(it, catalog) != null },
    collapsedCap = 5,
    title = localizedString("mood.betterDays.title"),
    identifier = "insights.mood.betterDays",
    id = { it.id },
) { MoodBetterDayRowView(it, resolvedLabel = MoodBetterDayRowView.label(it, catalog).orEmpty(), resolvedSymbol = MoodBetterDayRowView.symbol(it)) }

internal object MoodBetterDayRowView {
    /** Null for what this build cannot name: nothing is guessed about it. A tag is the person's own and always has words. */
    fun label(factor: BetterDayFactor, catalog: MoodTagCatalog): String? {
        MoodCustomTagLabel.resolve(factor.label)?.let { return it }
        return when (factor.source) {
            BetterDayFactor.Source.tag -> MoodInfluenceRowView.tagLabel(factor.labelKey, factor.key, catalog)
            BetterDayFactor.Source.metric -> metricLabel(factor.key)
            BetterDayFactor.Source.unknown -> factor.labelKey?.let(MoodTagCatalogL10n::known)
        }
    }

    fun symbol(factor: BetterDayFactor): String = when (factor.source) {
        BetterDayFactor.Source.tag -> MoodTagSFSymbol.symbol(forLucide = factor.icon) ?: "tag"
        BetterDayFactor.Source.metric -> metricSymbol(factor.key)
        BetterDayFactor.Source.unknown -> "circle"
    }

    fun directionCaption(`for`: BetterDayFactor): String = when (`for`.direction) {
        BetterDayFactor.Direction.up -> localized("Tends to go with higher mood")
        BetterDayFactor.Direction.down -> localized("Tends to go with lower mood")
        BetterDayFactor.Direction.unknown -> localized("mood.betterDays.direction.unknown")
    }

    fun directionSymbol(`for`: BetterDayFactor): String = when (`for`.direction) {
        BetterDayFactor.Direction.up -> "arrow.up"
        BetterDayFactor.Direction.down -> "arrow.down"
        BetterDayFactor.Direction.unknown -> "minus"
    }

    fun accessibilityValue(factor: BetterDayFactor): String =
        localized("%@, based on %lld days. %@ confidence.", directionCaption(factor), factor.n, MoodConfidencePill.label(factor.confidence))

    fun metricLabel(`for`: String): String? = when (`for`) {
        "sleep" -> localized("Sleep")
        "steps" -> localized("Steps")
        "pulse" -> localized("Resting pulse")
        "weight" -> localized("Weight")
        "bloodPressureSystolic" -> localized("Blood pressure")
        else -> ServerName.kind(`for`)?.displayName
    }

    fun metricSymbol(`for`: String): String = when (`for`) {
        "sleep" -> "bed.double"
        "steps" -> "figure.walk"
        "pulse" -> "heart"
        "weight" -> "scalemass"
        "bloodPressureSystolic" -> "waveform.path.ecg"
        else -> "chart.xyaxis.line"
    }
}

@Composable
internal fun MoodBetterDayRowView(factor: BetterDayFactor, resolvedLabel: String, resolvedSymbol: String) =
    RelationRow(resolvedLabel, resolvedSymbol, MoodBetterDayRowView.accessibilityValue(factor), factor.confidence) {
        Image(
            MoodBetterDayRowView.directionSymbol(factor),
            font = Font.hlSubhead.weight(if (factor.isPositive) Font.Weight.semibold else Font.Weight.regular),
            foregroundStyle = if (factor.isPositive) HLText.primary else HLText.secondary,
        )
    }
// inlined: named, visibleFactors, expanded, HLCard, HLRowGlyph, MoodShowMoreLink, hlText, insights.mood.betterDays.toggle: RelationsCard and RelationRow in MoodInfluenceCard.kt
// omitted: size 22: gone in iOS 1.7.3, the symbol stands in the column of HLRowGlyph
// inlined: HLSpace.md 0 of 1, HLSpace.sm 0 of 2, role prose 0 of 1: RelationsCard and RelationRow in MoodInfluenceCard.kt
// omitted: role factLabel 0 of 1: gone in iOS 1.7.3
