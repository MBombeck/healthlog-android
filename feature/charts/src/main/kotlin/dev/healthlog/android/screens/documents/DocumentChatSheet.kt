package dev.healthlog.android.screens.documents

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Circle
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLComposerBar
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSheetSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.documents.DocumentChatMessageRole
import dev.healthlog.android.stores.DocumentChatStore
import dev.healthlog.android.util.Task
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * Questions about one document, answered from this document alone. It looks
 * like the transcript of the coach; a line above says what the answers rest on.
 */
@Composable
fun DocumentChatSheet(store: DocumentChatStore, title: String) {
    LaunchedEffect(store) { store.loadHistory() }
    DisposableEffect(store) { onDispose(store::cancel) }
    HLSheetScaffold(title, Modifier.testTag("documents.chat.sheet"), size = HLSheetSize.Cover, action = HLSheetAction.done { store.cancel() }) {
        Column(Modifier.fillMaxSize().padding(LocalSafeAreaInsets.current)) {
            Caveat()
            Transcript(store, Modifier.weight(1f))
            store.errorState?.let { ErrorBanner(it) { Task { store.retry() } } }
            if (store.errorState?.isDeadEnd != true) {
                HLComposerBar(
                    store.draft, { store.draft = it }, localizedString("documents.chat.placeholder"),
                    Modifier.padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm), isBusy = store.isResponding, identifier = "documents.chat.composer", onSend = { submit(store) },
                )
            }
        }
    }
}

private fun submit(store: DocumentChatStore) {
    val text = store.draft.trim()
    if (text.isEmpty() || store.isResponding) return
    store.draft = ""
    Task { store.send(text) }
}

@Composable
private fun Caveat() = Row(
    Modifier.fillMaxWidth().background(HLSurface.secondary).padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.sm), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically,
) {
    Image("doc.text.magnifyingglass", Modifier.clearAndSetSemantics {}, HLTextRole.footnote.font, HLTextRole.footnote.color)
    Text(localizedString("documents.chat.caveat"), HLTextRole.footnote, Modifier.weight(1f))
}

@Composable
private fun Transcript(store: DocumentChatStore, modifier: Modifier) {
    val scroll = rememberScrollState()
    val still = LocalAccessibilityReduceMotion.current
    LaunchedEffect(store.messages, store.streamingText, store.isResponding, scroll.maxValue) { if (still) scroll.scrollTo(scroll.maxValue) else scroll.animateScrollTo(scroll.maxValue, tween(200, easing = EaseOut)) }
    Column(
        modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = HLLayout.pageMargin, vertical = HLSpace.md).testTag("documents.chat.transcript"), Arrangement.spacedBy(HLSpace.md),
    ) {
        if (store.isEmpty && store.errorState == null && !store.isLoadingHistory) {
            Text(localizedString("documents.chat.empty.title"), Modifier.padding(top = HLLayout.sectionGapBefore), font = Font.hlTitle3, foregroundStyle = HLText.primary)
        }
        for (turn in store.messages) key(turn.id) { DocumentChatBubble(turn.role, turn.text) }
        if (store.isResponding) if (store.streamingText.isEmpty()) DocumentChatTypingBubble() else DocumentChatBubble(DocumentChatMessageRole.assistant, store.streamingText)
    }
}

@Composable
private fun ErrorBanner(state: DocumentChatStore.ErrorState, retry: () -> Unit) = Column(
    Modifier
        .padding(horizontal = HLLayout.pageMargin)
        .padding(bottom = HLSpace.sm)
        .fillMaxWidth()
        .background(HLSurface.secondary, RoundedRectangle(HLRadius.md))
        .padding(HLSpace.md)
        .testTag("documents.chat.error"),
    Arrangement.spacedBy(HLSpace.sm),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        Image(DocumentChatSheet.icon(state), Modifier.clearAndSetSemantics {}, HLTextRole.factLabel.font, HLText.tertiary)
        Text(localizedString(DocumentChatSheet.message(state)), HLTextRole.factLabel, Modifier.weight(1f))
    }
    if (!state.isDeadEnd) HLButton(localizedString("documents.chat.retry"), Modifier.testTag("documents.chat.retry"), variant = HLButton.Variant.secondary, action = retry)
}

object DocumentChatSheet {
    fun message(state: DocumentChatStore.ErrorState): String = when (state) {
        DocumentChatStore.ErrorState.notIndexed -> "documents.chat.notIndexed"
        DocumentChatStore.ErrorState.consentRequired -> "documents.chat.consentRequired"
        DocumentChatStore.ErrorState.operatorDisabled -> "documents.chat.operatorDisabled"
        DocumentChatStore.ErrorState.recordNotPermitted -> "documents.chat.recordNotPermitted"
        DocumentChatStore.ErrorState.noProvider -> "documents.chat.noProvider"
        DocumentChatStore.ErrorState.limitReached -> "documents.chat.limitReached"
        DocumentChatStore.ErrorState.generic -> "documents.chat.error"
    }

    fun icon(state: DocumentChatStore.ErrorState): String = when (state) {
        DocumentChatStore.ErrorState.notIndexed -> "text.magnifyingglass"
        DocumentChatStore.ErrorState.consentRequired -> "lock.shield"
        DocumentChatStore.ErrorState.operatorDisabled, DocumentChatStore.ErrorState.noProvider -> "sparkles.slash"
        DocumentChatStore.ErrorState.recordNotPermitted -> "person.2.slash"
        DocumentChatStore.ErrorState.limitReached -> "hourglass"
        DocumentChatStore.ErrorState.generic -> "exclamationmark.triangle"
    }
}

/** Who speaks is told by the side and the surface, not by a colour. An answer is plain text. */
@Composable
private fun DocumentChatBubble(role: DocumentChatMessageRole, text: String) {
    val isUser = role == DocumentChatMessageRole.user
    val spoken = (if (isUser) localizedString("You: ") else localizedString("documents.chat.assistantPrefix")) + text
    Box(Modifier.fillMaxWidth().padding(start = if (isUser) HLSpace.xxl else 0.dp, end = if (isUser) 0.dp else HLSpace.xxl), if (isUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            Modifier
                .background(if (isUser) HLSurface.tertiary else HLColor.surfaceCanonicalDracula, RoundedRectangle(HLRadius.md))
                .padding(horizontal = HLSpace.md, vertical = HLSpace.sm)
                .clearAndSetSemantics { contentDescription = spoken },
            font = Font.hlBody, foregroundStyle = if (isUser) HLText.primary else HLColor.aiHeroInk,
        )
    }
}

@Composable
private fun DocumentChatTypingBubble() {
    val still = LocalAccessibilityReduceMotion.current
    var phase by remember { mutableIntStateOf(0) }
    LaunchedEffect(still) {
        while (!still) {
            delay(350.milliseconds)
            phase = (phase + 1) % 3
        }
    }
    val spoken = localizedString("documents.chat.typing")
    Row(
        Modifier.background(HLColor.surfaceCanonicalDracula, RoundedRectangle(HLRadius.md)).padding(horizontal = HLSpace.md, vertical = HLSpace.sm).clearAndSetSemantics { contentDescription = spoken },
        Arrangement.spacedBy(HLSpace.xs),
    ) { repeat(3) { Box(Modifier.size(6.dp).background(HLColor.aiHeroInk.opacity(if (!still && phase == it) 0.9 else 0.35), Circle)) } }
}

// omitted: closeBeside, hlCloseBeside: the questions beside the document of an iPad
// inlined: inputRow, showsInput, scrollToTail, emptyPrompt, dotOpacity, errorMessageKey, errorIcon: above
// inlined: HLSpace.xs 2 of 3: the title of the empty page stands in the column of the examples
