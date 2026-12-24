package dev.healthlog.android.screens.seizures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLFactGroup
import dev.healthlog.android.designsystem.HLFactRow
import dev.healthlog.android.designsystem.HLFlowLayout
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureEmergency
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureRescueEffect
import dev.healthlog.android.models.seizures.SeizureWord
import dev.healthlog.android.stores.SeizuresStore
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.util.Locale

object SeizureEventDetailScreen {
    /** What the page can show. A push opens it for a seizure that may not be there yet. */
    enum class Phase { shown, loading, failed, missing }

    fun phase(hasEvent: Boolean, diaryLoaded: Boolean, isLoading: Boolean, hasError: Boolean, notFound: Boolean): Phase = when {
        hasEvent -> Phase.shown
        isLoading -> Phase.loading
        hasError -> Phase.failed
        diaryLoaded && notFound -> Phase.missing
        else -> Phase.loading
    }

    /** The details, each only when it was noted: the key of its name, and what it says. */
    fun facts(event: SeizureEventDTO): List<Pair<String, String>> {
        fun list(words: List<SeizureWord>) = LocaleFormats.current.list(words.map { it.label }, Locale.getDefault())
        return buildList {
            if (event.semiology.isNotEmpty()) add("seizures.sheet.semiology" to list(event.semiology))
            if (event.postictal.isNotEmpty()) add("seizures.sheet.postictal" to list(event.postictal))
            if (event.injuries.isNotEmpty()) add("seizures.sheet.injuries" to list(event.injuries))
            if (event.emergency != SeizureEmergency.noneNoted && event.emergency != SeizureEmergency.unrecognized) add("seizures.sheet.emergency" to event.emergency.label)
            if (event.triggers.isNotEmpty()) add("seizures.sheet.triggers" to list(event.triggers))
            event.witnessed?.let { witnessed ->
                val answer = localized(if (witnessed) "seizures.answer.yes" else "seizures.answer.no")
                add("seizures.sheet.witnessed" to listOfNotNull(answer, if (witnessed) event.witnessRole?.label else null).joinToString(", "))
            }
        }
    }
}

/** One seizure: what was noted about it, and the rescue doses. [day] is where to look for one that is not loaded. */
@Composable
fun SeizureEventDetailScreen(store: SeizuresStore, eventID: String, onBack: () -> Unit, day: Instant? = null) {
    val event = store.event(id = eventID)
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showAddDose by rememberSaveable { mutableStateOf(false) }
    // From a push it may lie in no diary yet, or before the one that is loaded.
    LaunchedEffect(Unit) { if (store.event(id = eventID) == null) store.resolve(eventID = eventID, near = day) }
    val phase = SeizureEventDetailScreen.phase(
        hasEvent = event != null,
        diaryLoaded = store.diary != null,
        isLoading = store.isLoading || eventID in store.lookingUpIDs,
        hasError = store.lastError != null,
        notFound = eventID in store.notFoundIDs,
    )
    HlDeleteConfirmation {
        HLNavigationPage(
            onBack,
            Modifier.testTag("seizures.detail"),
            title = event?.let { SeizurePresentation.typeName(of = it, `in` = store.diary) } ?: localizedString("seizures.detail.title"),
            actions = pageActions(event, store, edit = { showEdit = true }, deleted = LocalDismiss.current),
        ) {
            HLPage {
                when (phase) {
                    SeizureEventDetailScreen.Phase.loading -> HlStateFreeArea { HLInlineProgress() }
                    SeizureEventDetailScreen.Phase.failed -> HlStateFreeArea {
                        HLErrorState({ store.resolve(eventID = eventID, near = day) }, message = localizedString("seizures.loadError"))
                    }
                    SeizureEventDetailScreen.Phase.missing -> HlStateFreeArea {
                        HLEmptyState("waveform.path.ecg", localizedString("seizures.detail.notFound"), Modifier.testTag("seizures.detail.notFound"))
                    }
                    SeizureEventDetailScreen.Phase.shown -> event?.let { Details(it, store) { showAddDose = true } }
                }
            }
        }
    }
    Sheet(showEdit, { showEdit = false }) { store.event(id = eventID)?.let { SeizureEventSheet(store, editing = it) } }
    Sheet(showAddDose, { showAddDose = false }) { store.event(id = eventID)?.let { SeizureRescueDoseSheet(store, it) } }
}

@Composable
private fun pageActions(event: SeizureEventDTO?, store: SeizuresStore, edit: () -> Unit, deleted: () -> Unit): HLTabHeaderActions {
    val editTitle = localizedString("seizures.detail.edit")
    val entry = rememberDeleteMenuEntry(
        HLDeleteAction.confirmed(title = localizedString("seizures.sheet.deleteTitle"), message = localizedString("seizures.sheet.deleteBody")) {
            if (event != null && store.delete(event)) deleted()
        },
    )
    if (event == null) return HLTabHeaderActions.none
    return HLTabHeaderActions(
        HLTabHeaderAction.more(identifier = "seizures.detail.menu") {
            Button(editTitle, systemImage = "pencil", action = edit)
            HLDeleteMenuItem(entry)
        },
    )
}

@Composable
private fun Details(event: SeizureEventDTO, store: SeizuresStore, addDose: () -> Unit) {
    HeaderCard(event)
    val facts = SeizureEventDetailScreen.facts(event)
    if (facts.isNotEmpty()) HLCard { HLFactGroup { for ((label, value) in facts) HLFactRow(localizedString(label), value) } }
    if (!event.note.isNullOrEmpty()) {
        HLCard {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                HLCardLabel(localizedString("seizures.sheet.note"))
                Text(event.note!!, HLTextRole.prose)
            }
        }
    }
    RescueSection(event, store, addDose)
    store.lastError?.let { HLFormErrorText(it) }
    SeizurePresentation.loggedBy(event)?.let { Text(it, HLTextRole.footnote, Modifier.fillMaxWidth()) }
}

@Composable
private fun HeaderCard(event: SeizureEventDTO) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        HLFactGroup {
            HLFactRow(localizedString("seizures.sheet.onset"), SeizurePresentation.onset(event))
            HLFactRow(localizedString("seizures.sheet.duration"), durationValue(event))
            if (event.count > 1) HLFactRow(localizedString("seizures.sheet.count"), HLNumberFormat.decimal(event.count.toDouble(), fractionDigits = 0))
            HLFactRow(localizedString("seizures.sheet.certainty"), event.certainty.label)
            HLFactRow(localizedString("seizures.sheet.sleepState"), event.sleepState.label)
            event.effectiveIlaeType?.takeIf { it != SeizureIlaeType.unrecognized }?.let { HLFactRow(localizedString("seizures.types.ilaeType"), it.label) }
        }
        val overT1 = event.flags.overT1 == true
        val prolonged = event.flags.prolonged == true
        if (overT1 || prolonged) {
            HLFlowLayout {
                if (overT1) HLBadge(localizedString("seizures.event.flag.overT1"), tone = HLBadge.Tone.warning)
                if (prolonged) HLBadge(localizedString("seizures.event.flag.prolonged"), tone = HLBadge.Tone.warning)
            }
            HLSourcesLink(MedicalSourceTopic.Seizures)
        }
    }
}

/** How long, and whether that was timed or guessed. */
private fun durationValue(event: SeizureEventDTO): String =
    SeizurePresentation.duration(event.durationSec).let { if (event.durationSec == null) it else "$it, ${event.durationSource.label}" }

@Composable
private fun RescueSection(event: SeizureEventDTO, store: SeizuresStore, addDose: () -> Unit) {
    HLSectionHeader(localizedString("seizures.rescue.title"), rank = HLSectionRank.area)
    HLCard {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            if (event.rescueDoses.isEmpty()) Text(localizedString("seizures.rescue.none"), HLTextRole.note)
            for (dose in event.rescueDoses) key(dose.id) { SeizureRescueDoseRow(store, dose) }
            HLButton(
                localizedString("seizures.rescue.add"), Modifier.testTag("seizures.rescue.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = addDose,
            )
            Text(localizedString("seizures.rescue.intakeHint"), HLTextRole.footnote)
        }
    }
}

/** One rescue dose, and what it did, which can be said later. */
@Composable
fun SeizureRescueDoseRow(store: SeizuresStore, dose: SeizureRescueDoseDTO) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        Text(dose.medicationName.ifEmpty { localizedString("seizures.rescue.medication") }, HLTextRole.rowTitle, Modifier.weight(1f).alignByBaseline())
        SeizureDateFormat.parse(dose.givenAt)?.let { Text(HLTimeFormat.time(it, UserDefaults.standard), HLTextRole.rowSubtitle, Modifier.alignByBaseline()) }
    }
    SeizurePresentation.doseLine(dose)?.let { Text(it, HLTextRole.rowSubtitle) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
        Row(Modifier.weight(1f)) {
            Menu(
                {
                    for (effect in SeizureRescueEffect.choices) {
                        Button(effect.label, isSelected = effect == dose.effect) { Task { store.setRescueEffect(effect, dose) } }
                    }
                },
                Modifier.testTag("seizures.rescue.effect"),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    Image("chevron.up.chevron.down", font = HLTextRole.rowSubtitle.font, foregroundStyle = HLTextRole.rowSubtitle.color)
                    Text("${localizedString("seizures.rescue.effect")}: ${dose.effect.label}", HLTextRole.rowSubtitle)
                }
            }
        }
        HLDeleteButton(
            HLDeleteButton.Form.icon,
            HLDeleteAction.confirmed(
                title = localizedString("seizures.rescue.removeTitle"), message = localizedString("seizures.rescue.removeBody"), word = localizedString("seizures.rescue.remove"),
            ) { store.deleteRescueDose(dose) },
            Modifier.testTag("seizures.rescue.remove"),
            title = localizedString("seizures.rescue.remove"),
        )
    }
}
