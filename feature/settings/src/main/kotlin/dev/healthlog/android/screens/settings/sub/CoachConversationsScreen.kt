package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.healthlog.android.designsystem.HLAsyncListScreen
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlAcknowledgeAlert
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.HlSwipeDelete
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.models.CoachConversationDetailDTO
import dev.healthlog.android.models.CoachConversationMessageDTO
import dev.healthlog.android.models.CoachConversationSummaryDTO
import dev.healthlog.android.screens.coach.CoachBubble
import dev.healthlog.android.screens.coach.CoachProse
import dev.healthlog.android.screens.coach.CoachUnavailableCard
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.screens.settings.rememberPush
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CoachConversationHistoryStore
import dev.healthlog.android.util.Task

/**
 * The conversations the server keeps, to read again and to delete. It stands in
 * the settings of the coach and in its sheet, so the frame with the title
 * belongs to whoever opens it.
 */
@Composable
fun CoachConversationsScreen(container: AppContainer) {
    val store = container.overview.coachConversationHistoryStore
    val push = rememberPush()
    LaunchedEffect(store) { store.load() }
    HlAcknowledgeAlert(localizedString("Couldn't delete conversation"), store.deleteError, store::clearDeleteError) { it }
    if (store.isCoachDisabled) {
        HLPage { HlStateFreeArea { CoachUnavailableCard() } }
        return
    }
    HLAsyncListScreen(CoachConversationsScreen.phase(store), empty = {
        HLEmptyState("bubble.left.and.bubble.right", localizedString("No conversations yet"), message = localizedString("When you chat with the coach, your conversations are kept so you can pick them back up here — on any device."))
    }) {
        Section {
            for (conversation in store.conversations) {
                key(conversation.id) {
                    val title = CoachConversationsScreen.title(conversation)
                    ConversationRow(conversation, title, { store.deleteConversation(id = conversation.id) }) {
                        push(title) { CoachConversationDetailView(store, conversation) }
                    }
                }
            }
            HLLoadMoreRow(store.canLoadMore, store.isLoading, trigger = HLLoadMoreRow.Trigger.onAppear) { Task { store.loadMore() } }
        }
    }
}

object CoachConversationsScreen {
    fun phase(store: CoachConversationHistoryStore): HLLoadPhase = when {
        !store.isEmpty -> HLLoadPhase.Loaded
        !store.didLoad || store.isLoading -> HLLoadPhase.Loading
        // iOS says "no conversations yet" here, which is not known.
        store.error != null -> HLLoadPhase.Error { store.load() }
        else -> HLLoadPhase.Empty
    }

    @Composable
    fun title(conversation: CoachConversationSummaryDTO): String = conversation.title.ifEmpty { localizedString("Conversation") }
}

@Composable
private fun ConversationRow(conversation: CoachConversationSummaryDTO, title: String, onDelete: suspend () -> Unit, onOpen: () -> Unit) = HlSwipeDelete(
    HLDeleteAction.confirmed(
        localizedString("Delete this conversation?"), localizedString("This removes it from your server on all devices. This can't be undone."), perform = onDelete,
    ),
) { row ->
    // An entry and no menu: the whole row opens it, without a chevron.
    HLRowButton(onOpen, row.testTag("coachConversations.row.${conversation.id}")) {
        HLRow(title, detail = localizedString("%lld messages", conversation.messageCount))
    }
}

/** One conversation to read: what the coach folded away first, then the turns from the oldest on. */
@Composable
private fun CoachConversationDetailView(store: CoachConversationHistoryStore, conversation: CoachConversationSummaryDTO) {
    LaunchedEffect(conversation.id) { store.openConversation(id = conversation.id) }
    val detail = store.selected?.takeIf { it.id == conversation.id }
    HLPage {
        when {
            detail != null -> Transcript(detail)
            store.isLoadingDetail || store.error == null && !store.isCoachDisabled -> HlStateFreeArea { CenteredProgress() }
            store.isCoachDisabled -> HlStateFreeArea { CoachUnavailableCard() }
            else -> HlStateFreeArea { HLErrorState({ store.openConversation(id = conversation.id) }, message = localizedString("Couldn't load this conversation")) }
        }
    }
}

@Composable
private fun Transcript(detail: CoachConversationDetailDTO) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    detail.summary?.takeIf { it.isNotEmpty() }?.let { summary ->
        HLCard(localizedString("Earlier in this conversation")) { Text(summary, HLTextRole.factLabel) }
    }
    for (message in detail.messages) key(message.id) { MessageBubble(message) }
}

@Composable
private fun MessageBubble(message: CoachConversationMessageDTO) {
    val isUser = message.role == CoachChatRole.user
    val spoken = localizedString(if (isUser) "You: %@" else "Coach: %@", if (isUser) message.content else CoachProse.spoken(message.content))
    CoachBubble(message.content, isUser, Modifier.clearAndSetSemantics { contentDescription = spoken })
}

// inlined: connectedBody, content, loading, emptyState, conversationsList, summaryCard: the parts above
// inlined: ProgressView: CenteredProgress
// inlined: HLAsyncListSkeletonRows, hlRowLink, HLLayout.pageMargin 0 of 1: HLAsyncListScreen and HLRowLink
// inlined: t_past_conversations_93b8: the title of the page, coach.toolbar.pastConversations
