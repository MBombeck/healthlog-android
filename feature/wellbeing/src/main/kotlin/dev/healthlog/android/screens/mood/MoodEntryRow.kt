package dev.healthlog.android.screens.mood

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.MoodImage
import dev.healthlog.android.designsystem.relativeShort
import dev.healthlog.android.designsystem.scaledMetric
import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.MoodTagCatalog
import dev.healthlog.android.models.MoodTagCatalogL10n
import dev.healthlog.android.models.MoodTagDTO
import dev.healthlog.android.models.MoodTagKind
import dev.healthlog.android.util.localized

internal object MoodEntryRow {
    /** When, then what was rated and tagged, then the note on one line. */
    fun detailParts(`when`: String, rated: List<String>, tags: List<String>, freeTags: List<String>, note: String?): List<String?> =
        listOf(`when`) + rated + tags + freeTags.filter { !it.startsWith("note:") } + note?.split('\n', '\r', ' ', ' ')?.filter { it.isNotEmpty() }?.joinToString(" ")

    /** "Work: good", judged the way the slider does it. */
    fun ratedReadbacks(entry: MoodEntry, catalog: MoodTagCatalog): List<String> = entry.ratedFactors.map { factor ->
        val known = catalog.categories.firstNotNullOfOrNull { category -> category.tags.firstOrNull { it.key == factor.key } }
        val quality = MoodRatedQuality.resolve(factor.rating, known ?: MoodTagDTO(key = factor.key, labelKey = factor.key, icon = null, kind = MoodTagKind.rated))
        localized("mood.readback.ratedValue %@ %@", known?.localizedLabel ?: MoodTagCatalogL10n.resolve(factor.key), quality.localizedWord)
    }
}

/** One entry in every list of moods: the level, and in the second line what belongs to it. */
@Composable
fun MoodEntryRow(entry: MoodEntry, catalog: MoodTagCatalog, modifier: Modifier = Modifier) = HLRow(
    MoodCopy.levelLabel(entry.score),
    modifier,
    detail = HLRowDetail.joined(
        MoodEntryRow.detailParts(
            `when` = HLDateFormat.relativeShort(entry.recordedAt),
            rated = MoodEntryRow.ratedReadbacks(entry, catalog),
            tags = entry.tagKeys.map { catalog.label(forTagKey = it) ?: MoodTagCatalogL10n.resolve(it) },
            freeTags = entry.tags,
            note = entry.note,
        ),
    ),
    leading = { Face(entry.score) },
)

/** The face stands in the symbol column of the row and grows with it. A level without a name has no face. */
@Composable
private fun Face(score: Int?) {
    val side = Modifier.size(HLRowGlyph.columnWidth(forScaled = scaledMetric(HLLayout.rowIcon, relativeTo = Font.TextStyle.subheadline)))
    if (score != null) {
        MoodImage(score, side)
    } else {
        Box(side.clearAndSetSemantics {}, Alignment.Center) { Image("questionmark.circle", font = Font.hlIcon(HLIconSize.lg), foregroundStyle = HLText.tertiary) }
    }
}

// inlined: tagLabels, relativeFormatter: in the row
