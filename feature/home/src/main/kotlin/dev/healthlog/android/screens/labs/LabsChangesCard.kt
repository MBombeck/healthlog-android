package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.range
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labelKey
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.models.of
import dev.healthlog.android.stores.DismissedHintsStore
import dev.healthlog.android.util.localized

/** What changed since the last panel: each marker with its newest value and by how much it moved. */
@Composable
fun LabsChangesCard(changes: InsightsLabsChangesDTO?, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    if (changes?.hasContent != true) return
    HLCard(
        localizedString("clinicalSignals.labs.title"), modifier.testTag("labs.clinicalSignals.changes"), subtitle = LabsChangesCard.sinceLine(changes), layout = HLCardLayout.rows,
        trailing = onDismiss?.let { dismiss ->
            { HLDismissButton(Modifier.testTag("labs.clinicalSignals.dismiss"), localizedString("clinicalSignals.labs.dismiss"), dismiss) }
        },
    ) {
        for (change in changes.changes) {
            val status = LabRangeStatus.entries.firstOrNull { it.rawValue == change.status }?.takeIf { it != LabRangeStatus.unknown }
            val value = LabsChangesCard.valueLabel(change)
            val delta = LabsChangesCard.deltaLine(change)
            val label = "${change.analyte}. $value. $delta. ${status?.let { localizedString(LabsChangesCard.labelKey(it)) } ?: localizedString("labs.range.unknown")}"
            HLRow(
                change.analyte, Modifier.clearAndSetSemantics { contentDescription = label }, detail = delta, value = value,
                status = status?.let { HLRowStatus(localizedString(LabsChangesCard.labelKey(it)), LabsChangesCard.icon(it), LabsChangesCard.tone(it)) },
            )
        }
    }
}

object LabsChangesCard {
    internal fun sinceLine(changes: InsightsLabsChangesDTO): String? {
        return localized("clinicalSignals.labs.since", changes.latestDate ?: return null, changes.previousDate ?: return null)
    }

    /** The newest value with its unit, every digit the server sent. */
    fun valueLabel(change: InsightsLabsChangesDTO.Change): String = LabUnit.appending(change.unit, to = format(change.latest))

    /** The change with its sign, and what it was before. */
    fun deltaLine(change: InsightsLabsChangesDTO.Change): String {
        val glyph = when (change.direction) {
            "up" -> "↑ "
            "down" -> "↓ "
            else -> ""
        }
        val signed = (if (change.delta > 0) "+" else "") + format(change.delta)
        return "$glyph$signed, ${localized("clinicalSignals.labs.previous")} ${format(change.previous)}"
    }

    /** The server has rounded these already. */
    fun format(value: Double): String = RecordedNumber.text(value)

    // From `LabRangeStatus+Presentation.swift`, for the rows of this card.

    internal fun labelKey(status: LabRangeStatus): String = when (status) {
        LabRangeStatus.inRange -> "labs.range.inRange"
        LabRangeStatus.below -> "labs.range.below"
        LabRangeStatus.above -> "labs.range.above"
        LabRangeStatus.unknown -> "labs.range.unknown"
    }

    internal fun tone(status: LabRangeStatus): HLBadge.Tone = when (status) {
        LabRangeStatus.inRange -> HLBadge.Tone.success
        LabRangeStatus.below, LabRangeStatus.above -> HLBadge.Tone.warning
        LabRangeStatus.unknown -> HLBadge.Tone.neutral
    }

    internal fun icon(status: LabRangeStatus): String? = when (status) {
        LabRangeStatus.inRange -> "checkmark"
        LabRangeStatus.below -> "arrow.down"
        LabRangeStatus.above -> "arrow.up"
        LabRangeStatus.unknown -> null
    }
}

/** The card as a hint of the account: closed for one panel, back with the next. */
object LabsChangesAccountHint {
    /** Null without a date. */
    fun hint(latestDate: String?): DismissedHint? = latestDate?.let { DismissedHint.of(DismissedHint.Family.labsChanges, member = it) }

    fun isClosed(latestDate: String?, `in`: DismissedHintsStore): Boolean = hint(latestDate)?.let(`in`::isDismissed) == true

    /** Whether closing reaches the account. Without that the card offers no closing. */
    fun closesOnAccount(latestDate: String?, `in`: DismissedHintsStore): Boolean = `in`.isAvailable && hint(latestDate) != null

    suspend fun close(latestDate: String?, `in`: DismissedHintsStore) {
        hint(latestDate)?.let { `in`.dismiss(it) }
    }
}

// inlined: ChangeRow, valueLabel, deltaLine, accessibilityText: the rows of the card
// omitted: LabsChangesDismissStore, dismissedPanelKey, dismissedPanelDate, setDismissedPanelDate: the laboratory page's own closing on an older server, with that page
