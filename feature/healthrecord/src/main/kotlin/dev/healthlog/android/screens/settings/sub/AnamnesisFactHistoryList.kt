package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AnamnesisCopy
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.util.localized
import java.time.Instant

/** Every answer of one kind with the time it held. */
@Composable
fun AnamnesisFactHistoryList(revisions: List<AnamnesisFactRevision>, kind: AnamnesisFactKind, modifier: Modifier = Modifier) = Column(
    modifier,
    Arrangement.spacedBy(HLSpace.sm),
) { for (row in AnamnesisHistoryRow.rows(kind, from = revisions)) key(row.id) { HistoryRow(row) } }

@Composable
private fun HistoryRow(row: AnamnesisHistoryRow) = Row(
    Modifier.semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(HLSpace.sm),
    Alignment.Top,
) {
    Image(
        if (row.isCurrent) "circle.fill" else "circle", Modifier.padding(top = HLSpace.xxs + HLSpace.hair), Font.hlCaption2,
        if (row.isCurrent) HLAccent.primary else HLText.secondary,
    )
    Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xxs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text(
                localizedString(row.labelKey), Modifier.weight(1f, fill = false),
                Font.hlFootnote.weight(if (row.isCurrent) Font.Weight.semibold else Font.Weight.regular), HLText.primary,
            )
            row.provenanceKey?.let { HLBadge(localizedString(it), tone = if (row.isCorrection) HLBadge.Tone.info else HLBadge.Tone.neutral) }
        }
        Text(row.validityText, font = Font.hlCaption2, foregroundStyle = HLText.secondary)
    }
}

/** What one line of the history says. */
data class AnamnesisHistoryRow(
    val id: String,
    /** The key of the answer. For one that cannot be read it is the key that says so, never a guess. */
    val labelKey: String,
    /** Null where the origin is a word this app does not know: then no badge. */
    val provenanceKey: String?,
    val validFrom: Instant,
    val validUntil: Instant?,
    val isCurrent: Boolean,
    val isCorrection: Boolean,
) {
    /** "Since 3 Nov 2026", or from and to. */
    val validityText: String
        get() = if (validUntil == null) {
            localized(AnamnesisCopy.validitySince, HLDateFormat.date(validFrom))
        } else {
            localized(AnamnesisCopy.validityRange, HLDateFormat.date(validFrom), HLDateFormat.date(validUntil))
        }

    companion object {
        /** The newest first. */
        fun rows(`for`: AnamnesisFactKind, from: List<AnamnesisFactRevision>): List<AnamnesisHistoryRow> =
            from.filter { it.kind == `for` }.sortedByDescending { it.validFrom }.map { revision ->
                val value = revision.value
                AnamnesisHistoryRow(
                    id = revision.id,
                    labelKey = if (value == null || revision.unreadable) AnamnesisCopy.unreadable else `for`.labelKey(value),
                    provenanceKey = revision.provenance.labelKey,
                    validFrom = revision.validFrom,
                    validUntil = revision.validUntil,
                    isCurrent = revision.isCurrent,
                    isCorrection = revision.isCorrection,
                )
            }
    }
}

/** The same words on the card and in the history. */
val AnamnesisFactRevision.validityText: String
    get() = AnamnesisHistoryRow.rows(kind, from = listOf(this)).firstOrNull()?.validityText ?: ""
