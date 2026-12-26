package dev.healthlog.android.screens.labs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.DismissedHint
import dev.healthlog.android.models.InsightsLabsChangesDTO
import dev.healthlog.android.models.RecordedNumber
import dev.healthlog.android.models.labs.LabRangeStatus
import dev.healthlog.android.models.labs.LabUnit
import dev.healthlog.android.screens.documents.DocumentFormat
import dev.healthlog.android.stores.DismissedHintsStore
import dev.healthlog.android.util.localized

/** What the newest panel changed against the one before. Nothing without two panels. */
@Composable
fun LabsChangesCard(changes: InsightsLabsChangesDTO, onDismiss: (() -> Unit)? = null) {
    if (!changes.hasContent) return
    HLCard(
        localizedString("clinicalSignals.labs.title"), Modifier.testTag("labs.clinicalSignals.changes"), subtitle = LabsChangesCard.sinceLine(changes), layout = HLCardLayout.rows,
        trailing = onDismiss?.let {
            { HLDismissButton(Modifier.testTag("labs.clinicalSignals.dismiss"), label = localizedString("clinicalSignals.labs.dismiss"), action = it) }
        },
    ) {
        for (change in changes.changes) key(change.id) { ChangeRow(change) }
    }
}

@Composable
private fun ChangeRow(change: InsightsLabsChangesDTO.Change) {
    val status = LabRangeStatus.entries.firstOrNull { it.rawValue == change.status }
    val value = LabsChangesCard.valueLabel(change)
    val delta = LabsChangesCard.deltaLine(change)
    val spoken = "${change.analyte}. $value. $delta. ${status?.localizedLabel.orEmpty()}"
    HLRow(change.analyte, Modifier.clearAndSetSemantics { contentDescription = spoken }, detail = delta, value = value, status = status?.rowStatus)
}

object LabsChangesCard {
    /** Both days as the rows of the page write them. iOS prints them as they came, 2026-11-18. */
    fun sinceLine(changes: InsightsLabsChangesDTO): String? {
        val latest = changes.latestDate ?: return null
        return changes.previousDate?.let { localized("clinicalSignals.labs.since", DocumentFormat.calendarDate(latest), DocumentFormat.calendarDate(it)) }
    }

    fun valueLabel(change: InsightsLabsChangesDTO.Change): String = LabUnit.appending(change.unit, to = format(change.latest))

    fun deltaLine(change: InsightsLabsChangesDTO.Change): String {
        val glyph = when (change.direction) {
            "up" -> "↑ "
            "down" -> "↓ "
            else -> ""
        }
        val signed = (if (change.delta > 0) "+" else "") + format(change.delta)
        return "$glyph$signed, ${localized("clinicalSignals.labs.previous")} ${format(change.previous)}"
    }

    /** Every digit the value was recorded with. */
    fun format(value: Double): String = RecordedNumber.text(value)

    /** What a closed card is remembered by; without a date the card is closed for good. */
    fun panelKey(changes: InsightsLabsChangesDTO): String = changes.latestDate ?: "__present__"
}

/** On the account, so that it is closed on every device. A newer panel brings the card back. */
object LabsChangesAccountHint {
    fun hint(latestDate: String?): DismissedHint? = latestDate?.let { DismissedHint.of(DismissedHint.Family.labsChanges, member = it) }

    fun isClosed(latestDate: String?, `in`: DismissedHintsStore): Boolean = hint(latestDate)?.let(`in`::isDismissed) == true

    fun closesOnAccount(latestDate: String?, `in`: DismissedHintsStore): Boolean = `in`.isAvailable && hint(latestDate) != null

    suspend fun close(latestDate: String?, `in`: DismissedHintsStore) {
        hint(latestDate)?.let { `in`.dismiss(it) }
    }
}

// inlined: LabsChangesDismissStore, dismissedPanelDate, dismissedPanelKey, setDismissedPanelDate: in :data, because the sign-out empties it
