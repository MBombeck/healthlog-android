package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CoachFactDTO
import dev.healthlog.android.screens.coach.CoachUnavailableCard
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CoachFactsStore
import dev.healthlog.android.util.localized
import java.util.Locale

/** What the coach remembered of the person, by kind. One fact goes with a swipe, all of them with the last row. */
@Composable
fun CoachMemoryScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.overview.coachFactsStore
    LaunchedEffect(store) { store.load() }
    HLNavigationPage(onBack, title = localizedString("What the assistant knows")) {
        if (store.isCoachDisabled) {
            HLPage { HlStateFreeArea { CoachUnavailableCard() } }
            return@HLNavigationPage
        }
        // A refused deletion with facts on the page: iOS puts the row back without a word.
        if (!store.isEmpty) HlAcknowledgeAlert(localizedString("Something went wrong"), store.error, store::clearError) { it }
        HLAsyncListScreen(CoachMemoryScreen.phase(store), empty = {
            HLEmptyState("brain.head.profile", localizedString("Nothing learned yet"), message = localizedString("coachMemory.empty.message"))
        }) { FactRows(store) }
    }
}

object CoachMemoryScreen {
    fun phase(store: CoachFactsStore): HLLoadPhase = when {
        !store.isEmpty -> HLLoadPhase.Loaded
        !store.didLoad -> HLLoadPhase.Loading
        store.error != null -> HLLoadPhase.Error { store.load() }
        else -> HLLoadPhase.Empty
    }

    /** A kind this app does not know yet stands with its own word. */
    fun categoryTitle(raw: String): String = when (raw.lowercase(Locale.ROOT)) {
        "" -> localized("General")
        "preference", "preferences" -> localized("Preferences")
        "health" -> localized("Health")
        "medication", "medications" -> localized("Medications")
        "routine", "routines" -> localized("Routines")
        "goal", "goals" -> localized("Goals")
        "lifestyle" -> localized("Lifestyle")
        else -> raw.take(1).uppercase(Locale.ROOT) + raw.drop(1)
    }
}

@Composable
private fun FactRows(store: CoachFactsStore) {
    for ((category, facts) in store.groupedByCategory) {
        key(category) {
            Section(header = { HLSectionHeader(CoachMemoryScreen.categoryTitle(category)) }) {
                for (fact in facts) key(fact.id) { FactRow(fact) { store.forget(fact) } }
            }
        }
    }
    Section {
        HLDeleteButton(
            HLDeleteButton.Form.row,
            HLDeleteAction.confirmed(
                localizedString("Forget everything?"), localizedString("The assistant will forget everything it has learned about you. This cannot be undone."),
            ) { store.forgetAll() },
            Modifier.testTag("coachMemory.forgetAll"), title = localizedString("Forget everything"),
        )
    }
}

/** A sentence, so it wraps. */
@Composable
private fun FactRow(fact: CoachFactDTO, onForget: suspend () -> Unit) =
    HlSwipeDelete(HLDeleteAction.confirmed(localizedString("settings.coachMemory.forget.confirm.title"), perform = onForget)) { row ->
        Box(row.fillMaxWidth().heightIn(min = HLRowMetrics.minHeight).testTag("coachMemory.fact.${fact.id}"), Alignment.CenterStart) { HLRowTitle(fact.text) }
    }

// inlined: connectedBody, emptyRows: the page
// inlined: HLAsyncListSkeletonRows: HLAsyncListScreen
