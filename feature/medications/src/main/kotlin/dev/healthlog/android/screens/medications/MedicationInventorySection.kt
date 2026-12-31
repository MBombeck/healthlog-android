package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowConfiguration
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.InventorySanity
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationContainerType
import dev.healthlog.android.models.MedicationInventoryItemDTO
import dev.healthlog.android.models.MedicationSupplySummary

/**
 * The supply of a medication, whatever it comes in: what is left in all, then
 * one row per container. The total and the days it lasts are the server's.
 */
@Composable
fun MedicationInventorySection(
    medication: Medication,
    items: List<MedicationInventoryItemDTO>,
    summary: MedicationSupplySummary? = null,
    /** Already held against the threshold: null shows no days, 0 means used up. */
    runwayDays: Int? = null,
    /** A tap on a container. Null for a record this account may only read. */
    onEdit: ((MedicationInventoryItemDTO) -> Unit)? = null,
    onRegister: (() -> Unit)? = null,
    /** A tap on the minimum. Null while the server knows none. */
    onEditMinimum: (() -> Unit)? = null,
) {
    HLSectionHeader(
        localizedString("med.inventory.section.header"),
        rank = HLSectionRank.area,
        trailing = onRegister?.let { register ->
            {
                HLLinkButton(
                    localizedString("med.inventory.register.cta"), Modifier.testTag("medications.detail.inventory.register"), systemImage = "plus", action = register,
                )
            }
        },
    )
    if (MedicationInventorySection.isEmpty(medication.stockDosesRemaining, summary, items.size)) {
        HLCard(modifier = Modifier.testTag("medications.detail.inventory")) { HLEmptyNote(localizedString("med.inventory.summary.none")) }
        return
    }
    HLCard(modifier = Modifier.testTag("medications.detail.inventory"), layout = HLCardLayout.rows) {
        val line = MedicationInventorySection.summaryLine(medication.stockDosesRemaining, summary)
        when (line) {
            // The containers below carry the supply; a headline without a number would only say that nothing is known.
            MedicationInventorySection.SummaryLine.Unknown -> Unit
            is MedicationInventorySection.SummaryLine.Remaining ->
                SummaryRow(localizedString("med.inventory.summary.remainingOnly", line.doses), summary, runwayDays, medication.belowMinimumStock == true)
            is MedicationInventorySection.SummaryLine.RemainingOfTotal ->
                SummaryRow(localizedString("med.inventory.summary", line.doses, line.total), summary, runwayDays, medication.belowMinimumStock == true)
        }
        // Without a count there is nothing a minimum could be held against.
        if (onEditMinimum != null && line != MedicationInventorySection.SummaryLine.Unknown) MinimumRow(medication.minimumStockDoses, onEditMinimum)
        for (item in items) {
            key(item.id) {
                val row = @Composable { ItemRow(item, medication.effectiveUnitsPerDose) }
                if (onEdit == null) row() else HLRowButton({ onEdit(item) }, Modifier.testTag("medications.detail.inventory.item.${item.id}"), label = row)
            }
        }
    }
}

/** What sits in expired containers is said on the line below, never counted in. */
@Composable
private fun SummaryRow(title: String, summary: MedicationSupplySummary?, runwayDays: Int?, isBelowMinimum: Boolean) = HLRowLayout(
    title,
    subtitle = MedicationInventorySection.expiredUnitsString(summary)?.let { localizedString("med.inventory.expiredUnits", it) },
    // The sentence of the minimum is longer than a few days and would cut off how much is left.
    configuration = if (runwayDays == null && isBelowMinimum) HLRowConfiguration(stacking = HLRowConfiguration.Stacking.always) else HLRowConfiguration.standard,
    leading = { HLRowGlyph("shippingbox") },
    trailing = if (runwayDays == null && !isBelowMinimum) {
        null
    } else {
        {
            HLBadge(
                if (runwayDays != null) localizedString("med.inventory.runway", runwayDays) else localizedString("med.inventory.minimum.below"),
                Modifier.testTag(if (runwayDays != null) "medications.detail.inventory.runway" else "medications.detail.inventory.belowMinimum"),
                icon = "exclamationmark.triangle",
                tone = HLBadge.Tone.warning,
                form = HLBadge.Form.text,
            )
        }
    },
)

/** What the person wants to have at hand at least. The server says when it is not reached. */
@Composable
private fun MinimumRow(doses: Int?, onEdit: () -> Unit) = HLRowButton(onEdit, Modifier.testTag("medications.detail.inventory.minimum")) {
    HLRowLayout(
        localizedString(if (doses == null) "med.inventory.minimum.none" else "med.inventory.minimum.label"),
        leading = { HLRowGlyph("bell") },
        trailing = doses?.let { { HLRowValue(it.toString()) } },
    )
}

@Composable
private fun ItemRow(item: MedicationInventoryItemDTO, unitsPerDose: Double) = HLRowLayout(
    if (item.unitsTotal == null) {
        // What nobody counted is named by what it is.
        (item.containerType ?: MedicationContainerType.other).localizedLabel
    } else {
        localizedString(
            "med.inventory.item.doses",
            MedicationInventorySection.doseString(item.unitsRemaining, unitsPerDose),
            MedicationInventorySection.doseString(item.unitsTotal, unitsPerDose),
        )
    },
    // A date that cannot be is left out, never shown as 1970.
    subtitle = InventorySanity.validDate(item.expiresAt ?: item.printedExpiry)?.let { HLDateFormat.date(it, HLDateFormat.Style.abbreviated) },
    leading = { HLRowGlyph(item.containerType?.glyph) },
    trailing = {
        HLBadge(
            MedicationInventorySection.stateLabel(item.state),
            tone = if (item.state == "EXPIRED") HLBadge.Tone.critical else HLBadge.Tone.neutral,
            form = HLBadge.Form.text,
        )
    },
)
