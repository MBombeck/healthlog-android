package dev.healthlog.android.screens.illness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.illness.IllnessEpisodeDTO
import dev.healthlog.android.models.illness.IllnessLifecycle
import dev.healthlog.android.models.illness.IllnessType
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.trimmingWhitespaces
import java.time.Instant

/** The fields a new episode and an old one share. Both Swift sheets spell them out. */
open class EpisodeFormState(
    label: String,
    type: IllnessType,
    lifecycle: IllnessLifecycle,
    onsetAt: Instant,
    resolvedAt: Instant?,
    parentConditionId: String?,
    note: String,
) {
    /** The moment that is being changed, null for a new episode. */
    protected open val isStored: Boolean get() = false
    private val openedOnset = onsetAt
    private val openedResolved = resolvedAt
    internal val storedOnset: Instant? get() = openedOnset.takeIf { isStored }
    internal val storedResolved: Instant? get() = openedResolved.takeIf { isStored }

    var label by mutableStateOf(label)
    var type by mutableStateOf(type)
    var lifecycle by mutableStateOf(lifecycle)
        private set
    var onsetAt by mutableStateOf(onsetAt)
        private set
    var hasResolvedAt by mutableStateOf(resolvedAt != null)
    var resolvedAt: Instant by mutableStateOf(resolvedAt ?: maxOf(onsetAt, HLClock.now()))
    var parentConditionId: String? by mutableStateOf(parentConditionId)
    var note by mutableStateOf(note)
    var saveError: String? by mutableStateOf(null)
        protected set

    /** Every field the person can change, in one value to compare. */
    private val formFingerprint: List<Any?>
        get() = listOf(label, type, lifecycle, onsetAt, hasResolvedAt, resolvedAt, parentConditionId, note)

    /** The form as it opened. */
    private val baseline = formFingerprint

    val isDirty: Boolean get() = baseline != formFingerprint

    val canSave: Boolean
        get() {
            val now = HLClock.now()
            return label.trimmingWhitespaces().isNotEmpty() && onsetAt <= now && (!hasResolvedAt || resolvedAt in onsetAt..now)
        }

    fun onLifecycle(newValue: IllnessLifecycle) {
        lifecycle = newValue
        if (!newValue.allowsParent) parentConditionId = null
    }

    fun onOnset(newValue: Instant) {
        onsetAt = newValue
        if (resolvedAt < newValue) resolvedAt = newValue
    }
}

@Composable
internal fun EpisodeFormState.Sections(lifecycles: List<IllnessLifecycle>, parentCandidates: List<IllnessEpisodeDTO>) {
    Section(header = { HLSectionHeader(localizedString("illness.add.section.about")) }) {
        TextField(localizedString("illness.add.label"), label, { label = it })
        HLFormPicker(localizedString("illness.add.type"), type, { type = it }, IllnessType.entries) { it.localizedLabel }
        HLFormPicker(localizedString("illness.add.lifecycle"), lifecycle, { onLifecycle(it) }, lifecycles) { it.localizedLabel }
        if (lifecycle.allowsParent) {
            HLFormPicker(
                localizedString("illness.add.parent"), parentConditionId, { parentConditionId = it }, listOf<String?>(null) + parentCandidates.map { it.id },
            ) { id -> parentCandidates.firstOrNull { it.id == id }?.label ?: localizedString("illness.add.parent.none") }
        }
    }
    Section(header = { HLSectionHeader(localizedString("illness.add.section.onset")) }) {
        DatePicker(onsetAt, { onOnset(it) }, latest = HLClock.now(), stored = storedOnset) { HLRowTitle(localizedString("illness.add.onsetAt")) }
        Toggle(hasResolvedAt, { hasResolvedAt = it }) { HLRowTitle(localizedString("illness.add.resolved.toggle")) }
        if (hasResolvedAt) {
            DatePicker(resolvedAt, { resolvedAt = it }, earliest = onsetAt, latest = HLClock.now(), stored = storedResolved) { HLRowTitle(localizedString("illness.add.resolvedAt")) }
        }
    }
    Section(header = { HLSectionHeader(localizedString("illness.add.section.note")) }) {
        TextField(localizedString("illness.add.note"), note, { note = it }, growsVertically = true, minLines = 2, maxLines = 5)
    }
    saveError?.let { Section { HLFormErrorText(it) } }
}
