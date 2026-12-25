package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.repositories.OutboxHeldGroup
import dev.healthlog.android.repositories.OutboxHoldReason
import dev.healthlog.android.repositories.heldGroups
import dev.healthlog.android.repositories.rearmHeld
import dev.healthlog.android.repositories.runOnce
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.tryOrNull

/**
 * The entries the outbox holds back, one line per reason, and one button that
 * sends them all again. "Waiting for a connection" counts only what goes out by
 * itself, so a held entry shows nowhere else. The page of iOS this card stands
 * on counts what HealthKit hands over; here it stands on the page of the server.
 * Why these rows wait is in the (i) of that page, which is there while the card is.
 */
@Composable
internal fun HeldWritesCard(container: AppContainer, onShown: (Boolean) -> Unit) {
    var heldGroups by remember { mutableStateOf(emptyList<OutboxHeldGroup>()) }
    var rearmedCount by remember { mutableStateOf<Int?>(null) }
    var isRearming by remember { mutableStateOf(false) }
    suspend fun loadHeldWrites() {
        heldGroups = tryOrNull { container.outbox.heldGroups() } ?: heldGroups
    }
    // An entry can be held or go out while the page stands.
    LaunchedEffect(container) {
        loadHeldWrites()
        container.outbox.changes.collect { loadHeldWrites() }
    }

    /** Then one pass, so they go out now and not at the next occasion. */
    suspend fun rearmHeldWrites() {
        if (isRearming) return
        isRearming = true
        try {
            rearmedCount = tryOrNull { container.outbox.rearmHeld() } ?: 0
            container.outboxReplay.runOnce()
            loadHeldWrites()
        } finally {
            isRearming = false
        }
    }
    val isShown = heldGroups.isNotEmpty() || rearmedCount != null
    LaunchedEffect(isShown) { onShown(isShown) }
    if (!isShown) return
    HLCard(localizedString("settings.hkdiag.held_title"), Modifier.testTag("settings.hkdiag.heldWrites")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (group in heldGroups) HLSettingsStatRow(heldReasonText(group.reason), "${group.count}", wrapsLabel = true)
            if (heldGroups.isNotEmpty()) {
                HLSettingsActionRow(
                    localizedString("settings.hkdiag.held_resend"), HLSettingsActionRow.Presents.confirm, Modifier.testTag("settings.hkdiag.heldResend"),
                    icon = "arrow.clockwise", enabled = !isRearming,
                ) { Task { rearmHeldWrites() } }
            }
            rearmedCount?.let { Text(localizedString("settings.hkdiag.held_resend_result %lld", it), HLTextRole.rowSubtitle) }
        }
    }
}

@Composable
private fun heldReasonText(reason: OutboxHoldReason): String = when (reason) {
    is OutboxHoldReason.ServerRefused -> localizedString("settings.hkdiag.held_reason_refused %lld", reason.status)
    is OutboxHoldReason.ModuleDisabled -> localizedString("settings.hkdiag.held_reason_module %@", reason.module)
    is OutboxHoldReason.Unmappable -> localizedString("settings.hkdiag.held_reason_unmappable")
    is OutboxHoldReason.RefusalNotRecorded -> localizedString("settings.hkdiag.held_reason_not_recorded")
    is OutboxHoldReason.RetryBudgetExhausted -> localizedString("settings.hkdiag.held_reason_budget")
    is OutboxHoldReason.UnconfirmedTooLong -> localizedString("settings.hkdiag.held_reason_unconfirmed")
}

// inlined: heldWritesCard, heldRow, loadHeldWrites, rearmHeldWrites: HeldWritesCard
