package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLDisclosureChevron
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLIconButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.models.Medication

object CollapsedMedicationsSection {
    /** The one control of a row. */
    class RowAction(
        val systemImage: String,
        val accessibilityLabel: @Composable (Medication) -> String,
        val identifierPrefix: String,
        val perform: (Medication) -> Unit,
    )
}

/**
 * The folded list under the active medications, shared by "Hidden" and
 * "Archived", so both have the same head, count, rows and button.
 */
@Composable
fun CollapsedMedicationsSection(
    title: String,
    medications: List<Medication>,
    countAccessibilityLabel: String,
    isExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    detail: @Composable (Medication) -> String,
    /** Per row: an ended course opens where another one is restored. */
    action: (Medication) -> CollapsedMedicationsSection.RowAction,
    footer: String? = null,
) {
    HLSectionHeader(title) {
        Text(
            "${medications.size}",
            Modifier.semantics { contentDescription = countAccessibilityLabel },
            HLTextRole.footnote.font.monospacedDigit(),
            HLTextRole.footnote.color,
        )
    }
    // `DisclosureGroup`: the label with the chevron of the system behind it, the rows right below.
    Column(Modifier.fillMaxWidth()) {
        val state = localizedString(if (isExpanded) "medications.section.list.collapse" else "medications.section.list.expand")
        Button({ onExpandedChange(!isExpanded) }, Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), verticalAlignment = Alignment.CenterVertically) {
                // The heading above says what it is; this only what the tap does.
                Text(state, HLTextRole.prose, Modifier.weight(1f))
                HLDisclosureChevron(expanded = isExpanded)
            }
        }
        AnimatedVisibility(
            isExpanded,
            enter = fadeIn(hlAnimation(swiftUISmooth())) + expandVertically(hlAnimation(swiftUISmooth())),
            exit = fadeOut(hlAnimation(swiftUISmooth())) + shrinkVertically(hlAnimation(swiftUISmooth())),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLLayout.rowGap)) {
                for (medication in medications) key(medication.id) { MedicationRow(medication, detail(medication), action(medication)) }
                if (footer != null) Text(footer, HLTextRole.rowSubtitle, Modifier.padding(top = HLSpace.xxs))
            }
        }
    }
}

@Composable
private fun MedicationRow(medication: Medication, detail: String, action: CollapsedMedicationsSection.RowAction) =
    HLRowLayout(medication.name, subtitle = HLRowDetail.text(detail), trailing = {
        HLIconButton(action.systemImage, action.accessibilityLabel(medication), Modifier.testTag("${action.identifierPrefix}.${medication.id}")) {
            action.perform(medication)
        }
    })

/** Active medications hidden on this device. They go on; the button shows them in the list again. */
@Composable
fun HiddenMedicationsSection(medications: List<Medication>, isExpanded: Boolean, onExpandedChange: (Boolean) -> Unit, onUnhide: (Medication) -> Unit) =
    CollapsedMedicationsSection(
        title = localizedString("medications.section.hidden.title"),
        medications = medications,
        countAccessibilityLabel = localizedString("medications.section.hidden.count_a11y %@", "${medications.size}"),
        isExpanded = isExpanded,
        onExpandedChange = onExpandedChange,
        detail = { it.dose },
        action = {
            CollapsedMedicationsSection.RowAction(
                systemImage = "eye",
                accessibilityLabel = { localizedString("medications.hidden.unhide_a11y %@", it.name) },
                identifierPrefix = "medications.hidden.unhide",
                perform = onUnhide,
            )
        },
        footer = localizedString("medications.section.hidden.footer"),
    )
