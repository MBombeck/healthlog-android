package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.repositories.OutboxHeldGroup
import dev.healthlog.android.repositories.OutboxHoldReason
import dev.healthlog.android.repositories.OutboxKind
import dev.healthlog.android.repositories.SymptomEventsRepository
import dev.healthlog.android.repositories.UnsentEntry
import dev.healthlog.android.repositories.UnsentRecord.Subject
import dev.healthlog.android.repositories.discardUnsent
import dev.healthlog.android.repositories.heldGroups
import dev.healthlog.android.repositories.isListedWhenUnsent
import dev.healthlog.android.repositories.rearmHeld
import dev.healthlog.android.repositories.resendUnsent
import dev.healthlog.android.repositories.restoreUnsent
import dev.healthlog.android.repositories.unsentEntries
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull

/**
 * The entries the outbox holds back: what a person typed one by one, with its
 * value, its time and the reason, and what came from the health store as a
 * number for each reason. "Waiting for a connection" counts only what goes out
 * by itself, so a held entry shows nowhere else. The page of iOS this card
 * stands on counts what HealthKit hands over; here it stands on the page of the
 * server. Why these rows wait is in the (i) of that page, which is there while
 * the card is.
 */
@Composable
internal fun HeldWritesCard(container: AppContainer, onShown: (Boolean) -> Unit) {
    var entries by remember { mutableStateOf(emptyList<UnsentEntry>()) }
    var heldGroups by remember { mutableStateOf(emptyList<OutboxHeldGroup>()) }
    var rearmedCount by remember { mutableStateOf<Int?>(null) }
    var isRearming by remember { mutableStateOf(false) }
    var symptoms by remember { mutableStateOf(emptyMap<String, String?>()) }
    suspend fun loadHeldWrites() {
        entries = tryOrNull { container.outbox.unsentEntries() } ?: entries
        heldGroups = tryOrNull { container.outbox.heldGroups(among = ::isCounted) } ?: heldGroups
    }
    // An entry can be held or go out while the page stands.
    LaunchedEffect(container) {
        loadHeldWrites()
        container.outbox.changes.collect { loadHeldWrites() }
    }
    val subjects = entries.filter { it.record.reference != null }.map { it.record.subject }.toSet()
    LaunchedEffect(subjects) {
        container.loadKnownRecords(of = subjects)
        if (Subject.symptom in subjects) symptoms = tryOrNull { SymptomEventsRepository(container.api).definitions() }.orEmpty().associate { it.id to it.label }
    }

    /** One after another: a second tap while the first is on its way does nothing. */
    suspend fun sending(work: suspend () -> Unit) {
        if (isRearming) return
        isRearming = true
        try {
            work()
            loadHeldWrites()
        } finally {
            isRearming = false
        }
    }
    suspend fun sendAll() = sending {
        val counted = tryOrNull { container.outbox.rearmHeld(among = ::isCounted) } ?: 0
        rearmedCount = counted + entries.size
        container.outboxReplay.resendUnsent(entries.map { it.id })
    }
    suspend fun discard(entry: UnsentEntry) {
        val discarded = container.outboxReplay.discardUnsent(entry.id) ?: return
        container.undoCoordinator.enqueue(UnsentEntryText.discarded(entry.record)) { container.outboxReplay.restoreUnsent(discarded) }
    }
    val isShown = entries.isNotEmpty() || heldGroups.isNotEmpty() || rearmedCount != null
    LaunchedEffect(isShown) { onShown(isShown) }
    if (!isShown) return
    val text = UnsentEntryText(container.settingsStore.unitPreferences) { subject, id ->
        if (subject == Subject.symptom) symptoms[id]?.let { KnownRecord(it) } else container.knownRecord(subject, id)
    }
    HLCard(localizedString("settings.hkdiag.held_title"), Modifier.testTag("settings.hkdiag.heldWrites")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (entry in entries) {
                key(entry.id) {
                    UnsentEntryRow(
                        text.title(entry.record), text.detail(entry), asksAgain = entry.reason == OutboxHoldReason.TakenSince, enabled = !isRearming,
                        resend = { isConfirmed -> Task { sending { container.outboxReplay.resendUnsent(listOf(entry.id), isConfirmed) } } },
                        discard = { discard(entry) },
                    )
                }
            }
            for (group in heldGroups) HLSettingsStatRow(UnsentEntryText.reason(group.reason), "${group.count}")
            if (entries.size > 1 || heldGroups.isNotEmpty()) {
                HLSettingsActionRow(
                    localizedString(if (entries.isEmpty()) "settings.hkdiag.held_resend" else "sync.unsent.sendAll"), HLSettingsActionRow.Presents.confirm,
                    Modifier.testTag("settings.hkdiag.heldResend"), icon = "arrow.clockwise", enabled = !isRearming,
                ) { Task { sendAll() } }
            }
            rearmedCount?.let { Text(localizedString("settings.hkdiag.held_resend_result %lld", it), HLTextRole.rowSubtitle) }
        }
    }
}

/** What nobody typed has no name to show. */
private fun isCounted(kind: OutboxKind): Boolean = !kind.isListedWhenUnsent

/** A tap opens what can be done with the entry. */
@Composable
private fun UnsentEntryRow(title: String, detail: String?, asksAgain: Boolean, enabled: Boolean, resend: (Boolean) -> Unit, discard: suspend () -> Unit) {
    val action = HLDeleteAction.undoable(word = localizedString(if (asksAgain) "sync.unsent.sameOne" else "daily.action.discard"), perform = discard)
    val delete = rememberDeleteMenuEntry(action)
    val send = localizedString(if (asksAgain) "sync.unsent.anotherOne" else "settings.hkdiag.held_resend")
    HlSwipeDelete(action) { row ->
        Menu(
            {
                Button(send, "arrow.clockwise", identifier = "sync.unsent.resend") { resend(asksAgain) }
                HLDeleteMenuItem(delete, identifier = "sync.unsent.discard")
            },
            row.testTag("sync.unsent.row"), enabled,
        ) { HLRow(title, detail = detail, accessory = HLRowAccessory.Menu) }
    }
}

// inlined: heldWritesCard, heldRow, loadHeldWrites, rearmHeldWrites: HeldWritesCard
// inlined: heldReasonText: UnsentEntryText.reason
