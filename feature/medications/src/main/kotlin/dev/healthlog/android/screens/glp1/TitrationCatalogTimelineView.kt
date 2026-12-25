package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.pharmacokinetics.GLP1DrugCatalog

/** The schedule of the label up to the dose that was recorded. It names no next step. */
@Composable
fun TitrationCatalogTimelineView(steps: List<TitrationCatalogTimeline.Step>, drugID: GLP1DrugCatalog.DrugID) {
    if (steps.isEmpty()) return
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLCardLabel(localizedString("medication.titration.plan.title"))
        Column(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { index, step -> TitrationCatalogRow(step, isLast = index == steps.lastIndex) }
        }
        Text(localizedString("Per the manufacturer's guide — discuss any change with your doctor."), HLTextRole.footnote)
        HLSourcesLink(MedicalSourceTopic.Titration(drugID.rawValue))
    }
}

@Composable
private fun TitrationCatalogRow(step: TitrationCatalogTimeline.Step, isLast: Boolean) {
    val dose = TitrationLadderSection.formatDose(step.doseMg)
    val spoken = "$dose, " + localizedString(if (step.isCurrent) "medication.titration.plan.a11y.current" else "medication.titration.plan.a11y.past")
    val tint = HLAccent.userBrandTint
    val line = HLColor.separator
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }.drawBehind {
            val radius = 10.dp.toPx()
            val top = HLSpace.xs.toPx()
            val stroke = 1.5.dp.toPx()
            val center = Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - radius else radius, top + radius)
            if (step.isCurrent) drawCircle(tint.opacity(0.12), radius, center)
            drawCircle(if (step.isCurrent) tint else line, radius - stroke / 2, center, style = Stroke(stroke))
            if (step.isCurrent) drawCircle(tint, 3.5.dp.toPx(), center)
            if (!isLast) drawLine(line, Offset(center.x, top + 2 * radius), Offset(center.x, size.height + top), stroke)
        },
        Arrangement.spacedBy(HLSpace.md),
    ) {
        Spacer(Modifier.width(20.dp))
        Text(
            dose, Modifier.padding(vertical = HLSpace.xs), (if (step.isCurrent) HLRowTitle.font else Font.hlSubhead).monospacedDigit(),
            if (step.isCurrent) HLText.primary else HLText.secondary,
        )
    }
}

// inlined: rail, node, accessibilityLabel: TitrationCatalogRow
// inlined: size 7: the inner circle is drawn with a diameter of 7 dp
