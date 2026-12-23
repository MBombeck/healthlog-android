package dev.healthlog.android.porting

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.util.HLNumberFormat
import java.util.UUID

// region environment
data class HLContainerGap(val before: Dp, val after: Dp) {
    companion object {
        val none = HLContainerGap(before = 0.dp, after = 0.dp)
    }
}

val LocalHlContainerGap = compositionLocalOf { HLContainerGap.none }

/** `.hlContainerGap(_:)` */
@Composable
fun HlContainerGap(spacing: Dp, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalHlContainerGap provides HLContainerGap(before = spacing, after = spacing), content = content)
// endregion

// region view-builder
@Composable
fun HLCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != null) HLCardHeader(title, trailing)
        content()
    }
}

@Composable
private fun HLCardHeader(title: String, trailing: (@Composable () -> Unit)?) {
    if (LocalDynamicTypeSize.current.isAccessibilitySize) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HLCardTitle(title)
            trailing?.invoke()
        }
    } else {
        // HStack(alignment: .firstTextBaseline) with a Spacer: the title takes what the trailing part leaves.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HLCardTitle(title, Modifier.weight(1f).alignByBaseline())
            if (trailing != null) Row(Modifier.alignByBaseline()) { trailing() }
        }
    }
}

@Composable
private fun HLCardTitle(title: String, modifier: Modifier = Modifier) =
    BasicText(title, modifier.semantics { heading() }, TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp))
// endregion

// region state-class
/** The `@State` of `AddMedicationSheet`. Its private subviews are the extensions below, in the Swift order. */
class AddMedicationSheetState {
    var name by mutableStateOf("")
    val times = mutableStateListOf(ScheduleTimeRow(hour = 8))
    private var baseline: List<Any?>? = null

    val formFingerprint: List<Any?>
        get() = listOf(name, times.map { it.hour })
    val isDirty: Boolean
        get() = baseline?.let { it != formFingerprint } ?: false

    fun onAppear() {
        if (baseline == null) baseline = formFingerprint
    }
}

data class ScheduleTimeRow(val hour: Int, val id: UUID = UUID.randomUUID())

@Composable
fun AddMedicationSheet(state: AddMedicationSheetState = remember { AddMedicationSheetState().apply { onAppear() } }) {
    Column {
        state.scheduleSection()
        if (state.isDirty) BasicText("•", Modifier.testTag("sheet.dirty"))
    }
}

// region for-each
@Composable
private fun AddMedicationSheetState.scheduleSection() = HLCard {
    for ((index, row) in times.withIndex()) {
        key(row.id) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("Time ${index + 1}: ${row.hour}", Modifier.weight(1f))
                if (times.size > 1) {
                    BasicText(
                        "Remove",
                        Modifier.testTag("time.remove.$index").clickable(role = Role.Button) { times.removeAll { it.id == row.id } },
                    )
                }
            }
        }
    }
    if (times.size < 4) {
        BasicText("Add", Modifier.testTag("time.add").clickable(role = Role.Button) { times += ScheduleTimeRow(hour = 12) })
    }
}
// endregion
// endregion

// region text
@Composable
fun HLValueText(value: Double, unit: String, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp)) {
            append(HLNumberFormat.decimalMaximumFractionDigits(value, 1))
        }
        append(HLNumberFormat.narrowNoBreakSpace)
        withStyle(SpanStyle(fontSize = 15.sp, color = Color.Gray)) { append(unit) }
    }
    BasicText(text, modifier)
}
// endregion

// region identifiers
@Composable
fun ErrorBanner(message: String, errorID: String?, copy: (String) -> Unit) {
    Row(
        // .accessibilityElement(children: .combine) with its own label and value:
        // one element, nothing below it is read.
        Modifier.clearAndSetSemantics {
            testTag = "hl.errorBanner"
            contentDescription = "Error"
            stateDescription = message
            if (errorID != null) {
                customActions = listOf(CustomAccessibilityAction("Copy ID") { copy(errorID); true })
            }
        },
    ) {
        BasicText(message)
        if (errorID != null) BasicText(errorID)
    }
}

@Composable
fun FactRow(label: String, value: String) {
    // .accessibilityElement(children: .combine) alone: the texts below are joined.
    Row(Modifier.testTag("fact.row").semantics(mergeDescendants = true) {}) {
        BasicText(label, Modifier.weight(1f))
        BasicText(value)
    }
}
// endregion
