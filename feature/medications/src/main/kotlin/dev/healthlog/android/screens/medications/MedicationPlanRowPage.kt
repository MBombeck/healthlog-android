package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationScheduleDTO
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.repositories.MedicationPlanRows

/** The `@State` of the page. The edit it opened with is kept: a new row starts from the present moment, and another one would start later. */
private class PlanRowPageState(val target: MedicationPlanRowPage.Target, val model: MedicationPlanRowsModel) {
    /** The row as it opened; null for a new one. */
    val openedRow: MedicationScheduleDTO? = MedicationPlanRowPage.row(target, model.plan)
    private val start = openedRow?.let { MedicationPlanRowEdit.of(it) } ?: MedicationPlanRowEdit.new()
    var kind by mutableStateOf(start.kind)
        private set
    var sub by mutableStateOf(start.sub)
    private val openedTimes = ScheduleTimeRow.rows(start.times)
    var times by mutableStateOf(openedTimes)
    val opened: MedicationPlanRowEdit = start
    var errorText: String? by mutableStateOf(null)
    var isStored by mutableStateOf(false)

    fun onKind(kind: CadenceKind) {
        this.kind = kind
        times = times.take(maxOf(MedicationCadenceLogic.maxTimes(kind), 1))
    }

    /**
     * The row still stands where it was opened. After a change from elsewhere
     * another one may stand there, and this page must not write into it.
     */
    val isCurrent: Boolean
        get() = target == MedicationPlanRowPage.Target.Add || (openedRow != null && MedicationPlanRowPage.row(target, model.plan) == openedRow)

    /** The rhythm in words where only the times can be changed here. */
    val fixedRhythm: String? = openedRow?.let { MedicationPlanRowEdit.fixedRhythm(it) }

    private val moves: Map<TimeOfDay, TimeOfDay>
        get() {
            val byId = openedTimes.associate { it.id to it.time }
            return buildMap {
                for (row in times) {
                    val stored = byId[row.id] ?: continue
                    put(stored, row.time)
                }
            }
        }

    val current: MedicationPlanRowEdit
        get() = MedicationPlanRowEdit(kind = kind, sub = sub, times = ScheduleTimeRow.times(times), moves = moves)

    private val change: MedicationPlanChange
        get() = when (target) {
            is MedicationPlanRowPage.Target.Row -> MedicationPlanChange.Edit(index = target.index, current)
            is MedicationPlanRowPage.Target.Add -> MedicationPlanChange.Add(current)
        }

    /** Null when the change can be written. */
    private val refusal: MedicationPlanRefusal.Reason?
        get() = try {
            model.plan?.applying(change)
            null
        } catch (refusal: MedicationPlanRefusal) {
            refusal.reason
        }

    val canSave: Boolean
        get() = !model.isWorking && isCurrent && model.plan != null && refusal == null

    /** Said while the times are set, so the greyed out check mark has a reason. */
    val clashText: String?
        get() = if (isStored || !isCurrent || refusal != MedicationPlanRefusal.Reason.clash) null else MedicationPlanRowsModel.sentence(MedicationPlanRefusal.Reason.clash)

    suspend fun save(onChanged: () -> Unit): Boolean {
        errorText = model.write(change)
        if (errorText != null) return false
        isStored = true
        onChanged()
        return true
    }

    suspend fun remove(index: Int, onChanged: () -> Unit): Boolean {
        errorText = model.write(MedicationPlanChange.Remove(index = index))
        if (errorText != null) return false
        onChanged()
        return true
    }
}

object MedicationPlanRowPage {
    sealed interface Target {
        data class Row(val index: Int) : Target

        data object Add : Target
    }

    internal fun row(target: Target, `in`: MedicationPlanRows?): MedicationScheduleDTO? = (target as? Target.Row)?.let { `in`?.rows?.getOrNull(it.index) }
}

/**
 * One schedule of a medication with more than one rhythm: how often and when,
 * for a stored one or a new one. Pushed inside the medication editor and saved
 * on its own.
 */
@Composable
fun MedicationPlanRowPage(target: MedicationPlanRowPage.Target, model: MedicationPlanRowsModel, onChanged: () -> Unit) {
    val state = remember { PlanRowPageState(target, model) }
    val stack = LocalHlSheetStack.current
    HlConfirmBar(
        HLSheetAction.save(isEnabled = state.canSave) { state.save(onChanged) },
        identifier = "med.plan.save",
        isDirty = !state.isStored && state.current.changes(state.opened),
        isBusy = model.isWorking,
    )
    HlDeleteConfirmation {
        HLForm(Modifier.testTag("med.plan.page")) {
            Section(
                header = { HLSectionHeader(localizedString("med.schedule.cadence.section")) },
                footer = if (state.fixedRhythm != null) ({ Text(localizedString("med.plan.rhythm.fixed.footer"), HLTextRole.note) }) else null,
            ) {
                if (state.fixedRhythm != null) {
                    HLRowTitle(state.fixedRhythm, Modifier.testTag("med.plan.rhythm.fixed"))
                } else {
                    CadencePicker(state.kind, state::onKind, state.sub, { state.sub = it }, kinds = MedicationPlanRowEdit.kinds)
                }
            }
            MedicationTimesSection(state.times, { state.times = it }, MedicationCadenceLogic.maxTimes(state.kind), footer = localizedString("med.plan.footer"))
            (state.errorText ?: state.clashText)?.let { Section { HLFormErrorText(it) } }
            if (target is MedicationPlanRowPage.Target.Row && state.isCurrent && model.plan?.canRemove(target.index) == true) {
                Section {
                    HLDeleteButton(
                        HLDeleteButton.Form.row,
                        HLDeleteAction.confirmed(title = localizedString("med.plan.delete.question")) { if (state.remove(target.index, onChanged)) stack?.pop() },
                        Modifier.testTag("med.plan.delete"),
                        title = localizedString("med.plan.delete.action"),
                        enabled = !model.isWorking,
                    )
                }
            }
        }
    }
}

/** The times of a schedule: one line each with its minus, and one more. */
@Composable
fun MedicationTimesSection(
    times: List<ScheduleTimeRow>,
    onTimes: (List<ScheduleTimeRow>) -> Unit,
    maxTimes: Int,
    modifier: Modifier = Modifier,
    footer: String? = null,
    /** What stands under a time, the dose of it in the editor of a medication. */
    under: (@Composable (time: TimeOfDay, index: Int) -> Unit)? = null,
) = Section(
    modifier,
    header = { HLSectionHeader(localizedString("med.schedule.times.header")) },
    footer = if (footer == null) null else ({ Text(footer, HLTextRole.note) }),
) {
    for ((index, row) in times.withIndex()) {
        key(row.id) {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.rowSpacing)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    // The red minus stands first, as in the system's edit mode.
                    if (times.size > 1) {
                        HLDeleteButton(
                            HLDeleteButton.Form.remove,
                            HLDeleteAction.undoable { onTimes(times.filter { it.id != row.id }) },
                            title = localizedString("Remove time"),
                        )
                    }
                    DatePicker(
                        ScheduleTimeRow.date(times, row.id),
                        { onTimes(ScheduleTimeRow.setting(times, row.id, it)) },
                        displayedComponents = setOf(DatePickerComponent.hourAndMinute),
                        spokenLabel = localizedString("med.form.time.label %lld", index + 1),
                    )
                }
                under?.invoke(row.time, index)
            }
        }
    }
    if (times.size < maxTimes) {
        HLSettingsActionRow(localizedString("med.schedule.times.add"), HLSettingsActionRow.Presents.create) {
            onTimes(times + ScheduleTimeRow(time = TimeOfDay(hour = 12, minute = 0)))
        }
    }
}
