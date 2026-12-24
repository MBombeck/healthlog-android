package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSwipeAction
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureIlaeClass
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces

/** The types of seizure of this person: set up once, then picked with one tap. */
@Composable
fun SeizureTypesScreen(store: SeizuresStore, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<SeizureTypeEditTarget?>(null) }
    val types = store.diary?.types.orEmpty()
    val add = { editing = SeizureTypeEditTarget.New }
    HLNavigationPage(
        onBack,
        Modifier.testTag("seizures.types"),
        title = localizedString("seizures.types.title"),
        actions = HLTabHeaderActions(HLTabHeaderAction.add(localizedString("seizures.types.newTitle"), "seizures.types.add", add)),
    ) {
        HLAsyncListScreen(
            phase = if (types.isEmpty()) HLLoadPhase.Empty else HLLoadPhase.Loaded,
            empty = {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
                    HLEmptyState(SeizureSymbols.module, localizedString("seizures.types.emptyTitle"), message = localizedString("seizures.types.emptyDescription")) {
                        HLButton(
                            localizedString("seizures.types.newTitle"), Modifier.testTag("seizures.types.empty.add"), systemImage = "plus",
                            variant = HLButton.Variant.secondary, action = add,
                        )
                    }
                    store.lastError?.let { HLFormErrorText(it) }
                }
            },
        ) {
            val (archived, active) = types.partition { it.archived }
            val row = @Composable { type: SeizureTypeDTO -> key(type.id) { TypeRow(type, store) { editing = SeizureTypeEditTarget.Edit(type) } } }
            if (active.isNotEmpty()) {
                Section(footer = { Text(localizedString("seizures.types.description")) }) { for (type in active.sortedBy { it.sortOrder }) row(type) }
            }
            if (archived.isNotEmpty()) {
                Section(header = { HLSectionHeader(localizedString("seizures.types.archived")) }) { for (type in archived) row(type) }
            }
            store.lastError?.let { Section { HLFormErrorText(it) } }
        }
    }
    Sheet(editing, { editing = null }) { SeizureTypeSheet(store, it.type) }
}

@Composable
private fun TypeRow(type: SeizureTypeDTO, store: SeizuresStore, edit: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.confirmed(title = localizedString("seizures.types.deleteTitle"), message = localizedString("seizures.types.deleteBody")) { store.deleteType(type) },
    also = listOf(
        HLSwipeAction(
            localizedString(if (type.archived) "seizures.types.unarchive" else "seizures.types.archive"), if (type.archived) "tray.and.arrow.up" else "archivebox",
        ) { Task { store.updateType(type.id, SeizureTypeWrite(archived = !type.archived)) } },
    ),
) { modifier ->
    HLRowButton(edit, modifier.testTag("seizures.types.row")) {
        HLRow(
            type.displayName,
            detail = SeizureTypeCopy.detail(type),
            status = SeizurePresentation.rescueName(type)?.let { HLRowStatus(localizedString("seizures.types.rescueLine %@", it)) },
            accessory = HLRowAccessory.Chevron,
            leading = { HLRowGlyph(SeizureSymbols.module) },
        )
    }
}

/** Which type the sheet edits. */
sealed interface SeizureTypeEditTarget {
    val type: SeizureTypeDTO?

    data object New : SeizureTypeEditTarget {
        override val type: SeizureTypeDTO? get() = null
    }

    data class Edit(override val type: SeizureTypeDTO) : SeizureTypeEditTarget
}

/** The words of the list of types. */
object SeizureTypeCopy {
    /** The name of ILAE, and how long it usually lasts where that is saved. */
    fun detail(type: SeizureTypeDTO): String = HLRowDetail.joined(
        listOf(type.ilaeType.label, type.usualDurationSec?.let { "${localized("seizures.types.usualDuration")} ${SeizureDateFormat.clock(it)}" }),
    ) ?: type.ilaeType.label

    /** The entry for a class reads "Not sure" and the class. */
    fun pickerName(type: SeizureIlaeType): String = if (type.isParent) localized("seizures.types.notSure %@", type.ilaeClass.label) else type.label
}

/** The `@State` of [SeizureTypeSheet] and its save. */
class SeizureTypeSheetState(private val store: SeizuresStore, val editing: SeizureTypeDTO?) {
    var label by mutableStateOf(editing?.label ?: "")
    var ilaeType by mutableStateOf(editing?.ilaeType?.takeIf { it != SeizureIlaeType.unrecognized } ?: SeizureIlaeType.focalUndetermined)
    var ilaeClass by mutableStateOf(ilaeType.ilaeClass)
        private set
    var minutes by mutableStateOf(SeizurePresentation.split(editing?.usualDurationSec).first)
    var seconds by mutableStateOf(SeizurePresentation.split(editing?.usualDurationSec).second)
    var saveError: String? by mutableStateOf(null)
        private set

    private val usualSeconds: Int? get() = SeizurePresentation.seconds(minutes = minutes, seconds = seconds)

    val canSave: Boolean
        get() {
            val typedDuration = minutes.isNotEmpty() || seconds.isNotEmpty()
            return label.trimmingWhitespaces().characterCount in 1..SeizureTypeWrite.labelMax && (!typedDuration || (usualSeconds ?: 0) > 0)
        }

    /** Another class begins with "not sure" within it. */
    fun onClass(newClass: SeizureIlaeClass) {
        ilaeClass = newClass
        if (ilaeType.ilaeClass != newClass) ilaeType = SeizureIlaeType.types(`in` = newClass).firstOrNull() ?: SeizureIlaeType.unclassified
    }

    suspend fun save(): Boolean {
        saveError = null
        val write = SeizureTypeWrite(
            label = label,
            ilaeType = ilaeType,
            usualDurationSec = usualSeconds?.let { RecordPatchField.Set(it) }
                ?: if (editing?.usualDurationSec == null) RecordPatchField.Unchanged else RecordPatchField.Clear,
        )
        val saved = if (editing != null) store.updateType(editing.id, write) else store.createType(write)
        if (saved == null) saveError = store.lastError ?: localized("seizures.saveError")
        return saved != null
    }
}

/** A new type, or one that is there. */
@Composable
fun SeizureTypeSheet(store: SeizuresStore, editing: SeizureTypeDTO?, state: SeizureTypeSheetState = remember { SeizureTypeSheetState(store, editing) }) = with(state) {
    HLSheetScaffold(
        localizedString(if (editing == null) "seizures.types.newTitle" else "seizures.types.editTitle"),
        action = if (editing == null) HLSheetAction.add(isEnabled = canSave) { save() } else HLSheetAction.save(isEnabled = canSave) { save() },
        isDirty = true,
    ) {
        HLForm {
            Section(footer = { Text(localizedString("seizures.types.labelHint")) }) {
                TextField(localizedString("seizures.types.label"), label, { label = it }, Modifier.testTag("seizures.types.label"))
            }
            Section(footer = { Text(localizedString("seizures.types.description")) }) {
                WordPicker(localizedString("seizures.types.class"), ilaeClass, { onClass(it) }, SeizureIlaeClass.choices)
                HLFormPicker(localizedString("seizures.types.ilaeType"), ilaeType, { ilaeType = it }, SeizureIlaeType.types(`in` = ilaeClass)) { SeizureTypeCopy.pickerName(it) }
            }
            DurationSection(
                localizedString("seizures.types.usualDuration"), localizedString("seizures.types.usualHint"), minutes, seconds, { minutes = it }, { seconds = it },
            )
            if (editing != null) PlanSection(editing)
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}

/** The plan and its medication, to read: both are set on the web. */
@Composable
private fun PlanSection(type: SeizureTypeDTO) = Section(
    header = { HLSectionHeader(localizedString("seizures.types.plan")) },
    footer = { Text(localizedString("seizures.plan.webHint")) },
) {
    val plan = type.plan
    if (plan != null) {
        Text(plan, HLTextRole.prose, Modifier.testTag("seizures.types.plan"))
    } else {
        Text(localizedString("seizures.types.noPlan"), HLTextRole.note)
    }
    SeizurePresentation.rescueName(type)?.let { Text(localizedString("seizures.types.rescueLine %@", it), HLTextRole.rowSubtitle) }
}

/** The `@State` of [SeizureRuleSheet] and its save. */
class SeizureRuleSheetState(private val store: SeizuresStore) {
    var rule by mutableStateOf(store.diary?.settings?.rule ?: SeizureClusterRule.standard)
    var saveError: String? by mutableStateOf(null)
        private set

    suspend fun save(): Boolean {
        saveError = null
        if (store.updateRule(rule)) return true
        saveError = store.lastError ?: localized("seizures.rule.invalid")
        return false
    }
}

/** From when on seizures are a cluster in this record, with the rule of NICE beside it. */
@Composable
fun SeizureRuleSheet(store: SeizuresStore, state: SeizureRuleSheetState = remember { SeizureRuleSheetState(store) }) = with(state) {
    val nice = store.diary?.settings?.niceRule ?: SeizureClusterRule.nice
    HLSheetScaffold(localizedString("seizures.rule.title"), action = HLSheetAction.save { save() }, isDirty = true) {
        HLForm {
            Section(
                header = { HLSectionHeader(SeizurePresentation.ruleText(rule)) },
                footer = { Text(localizedString("seizures.rule.explainer %lld %lld", nice.count, nice.windowHours)) },
            ) {
                CountStepper(
                    localizedString("seizures.rule.count"), rule.count, SeizureClusterRule.countRange, { rule = rule.copy(count = it) },
                    Modifier.testTag("seizures.rule.count"),
                )
                CountStepper(
                    localizedString("seizures.rule.hours"), rule.windowHours, SeizureClusterRule.windowRange, { rule = rule.copy(windowHours = it) },
                    Modifier.testTag("seizures.rule.hours"),
                )
            }
            saveError?.let { Section { HLFormErrorText(it) } }
        }
    }
}
// inlined: hlFreeAreaListRow: HLAsyncListScreen places the empty state
// inlined: new, edit: `New` and `Edit`, cases of an interface
