package dev.healthlog.android.designsystem

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.stores.SyncPhase
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.DeviceLocale
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.LocaleFormats
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

object SyncStatusCaption {
    /** What the line says. */
    sealed interface CaptionState {
        data object Preparing : CaptionState
        data class Syncing(val pending: Int) : CaptionState
        data class Queued(val count: Int) : CaptionState
        data object Transmitted : CaptionState
        data class LastSynced(val at: Instant) : CaptionState
        data class Attention(val attention: SyncAttention) : CaptionState
        data class FailedSince(val at: Instant) : CaptionState
        data class StaleSince(val at: Instant) : CaptionState
        data object Hidden : CaptionState
    }

    /** The line of the start page: every state, the last sync in the end. */
    fun resolve(
        firstLoginPreparing: Boolean,
        isInFlight: Boolean,
        lastSyncAt: Instant?,
        phase: SyncPhase = SyncPhase.idle,
        activeSyncCount: Int = 0,
        queuedWriteCount: Int = 0,
        showsDrainConfirmation: Boolean = false,
    ): CaptionState = when {
        firstLoginPreparing -> CaptionState.Preparing
        phase == SyncPhase.syncing || isInFlight -> CaptionState.Syncing(pending = activeSyncCount)
        (phase == SyncPhase.done || showsDrainConfirmation) && lastSyncAt != null -> CaptionState.Transmitted
        queuedWriteCount > 0 && lastSyncAt != null -> CaptionState.Queued(queuedWriteCount)
        lastSyncAt != null -> CaptionState.LastSynced(lastSyncAt)
        else -> CaptionState.Hidden
    }

    /** The line of every other page: only what needs attention. */
    fun resolveRealStateOnly(firstLoginPreparing: Boolean, attention: SyncAttention?, lastSyncAt: Instant?): CaptionState = when {
        firstLoginPreparing -> CaptionState.Preparing
        attention == null -> CaptionState.Hidden
        attention == SyncAttention.Failed && lastSyncAt != null -> CaptionState.FailedSince(lastSyncAt)
        attention is SyncAttention.Stale && lastSyncAt != null -> CaptionState.StaleSince(lastSyncAt)
        else -> CaptionState.Attention(attention)
    }

    internal fun syncTimeText(at: Instant): String =
        if (Calendar.current.isDate(at, inSameDayAs = HLClock.now())) HLDateFormat.time(at) else LocaleFormats.current.date(at, "MMMdjm", DeviceLocale.current, HLClock.zone())
}

/** The line with the state of the app. */
@Composable
fun SyncStatusCaption(screenLoading: Boolean = false, firstLoginPreparing: Boolean = false, realStateOnly: Boolean = false, modifier: Modifier = Modifier) {
    val syncState = LocalSyncState.current ?: return
    val state = if (realStateOnly) {
        // "Old" and "waiting" depend on the clock, so the state is read again once a minute.
        val now by produceState(HLClock.now(), syncState.pendingOutboxCount) {
            while (true) {
                value = HLClock.now()
                // A write that waits is worth a word after ten seconds, not only at the next minute.
                delay(if (syncState.pendingOutboxCount > 0) 10.seconds else 60.seconds)
            }
        }
        SyncStatusCaption.resolveRealStateOnly(firstLoginPreparing, syncState.attention(now), syncState.lastSync?.at)
    } else {
        SyncStatusCaption.resolve(
            firstLoginPreparing = firstLoginPreparing,
            isInFlight = screenLoading || syncState.isLoading,
            lastSyncAt = syncState.lastSync?.at,
            phase = syncState.phase,
            activeSyncCount = syncState.pendingSyncCount,
            queuedWriteCount = syncState.pendingOutboxCount,
            showsDrainConfirmation = syncState.showsDrainConfirmation,
        )
    }
    SyncStatusCaption(state, modifier)
}

/**
 * The quiet line at the foot of a page that says how current it is. States fade
 * into each other, at once with animations turned off. A count that goes down
 * is the same state: only its number rolls.
 */
@Composable
fun SyncStatusCaption(state: SyncStatusCaption.CaptionState, modifier: Modifier = Modifier) {
    val fade = hlAnimation(tween<Float>(250, easing = EaseInOut))
    AnimatedContent(
        targetState = state,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) using null },
        contentKey = { it.withoutCount },
        label = "sync",
    ) { shown ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (shown) {
                SyncStatusCaption.CaptionState.Preparing -> Line(localizedString("sync.status.preparing"), "sync.status.preparing")
                is SyncStatusCaption.CaptionState.Syncing ->
                    if (shown.pending == 0) {
                        Line(localizedString("sync.status.syncing"), "sync.status.syncing")
                    } else {
                        CountingLine(localizedString("sync.status.syncingCount %lld", shown.pending), "sync.status.syncingCount")
                    }
                is SyncStatusCaption.CaptionState.Queued -> CountingLine(localizedString("sync.status.queued %lld", shown.count), "sync.status.queued")
                SyncStatusCaption.CaptionState.Transmitted -> Line(localizedString("sync.status.transmitted"), "sync.status.transmitted")
                is SyncStatusCaption.CaptionState.LastSynced ->
                    Line(localizedString("sync.status.lastSynced %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.lastSynced")
                is SyncStatusCaption.CaptionState.FailedSince ->
                    Line(localizedString("sync.status.failedSince %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.attention")
                is SyncStatusCaption.CaptionState.StaleSince ->
                    Line(localizedString("sync.status.staleSince %@", SyncStatusCaption.syncTimeText(shown.at)), "sync.status.attention")
                is SyncStatusCaption.CaptionState.Attention -> Line(SyncActivityCopy.attention(shown.attention), "sync.status.attention")
                SyncStatusCaption.CaptionState.Hidden -> Unit
            }
        }
    }
}

/** What stays the same while only the number in the line changes. */
private val SyncStatusCaption.CaptionState.withoutCount: Any
    get() = when (this) {
        is SyncStatusCaption.CaptionState.Syncing -> if (pending == 0) this else SyncStatusCaption.CaptionState.Syncing::class
        is SyncStatusCaption.CaptionState.Queued -> SyncStatusCaption.CaptionState.Queued::class
        else -> this
    }

private val number = Regex("""\p{Nd}+(?:[.,\u00A0\u202F]\p{Nd}+)*""")

/** `countingText`: the words stand still and the number rolls down. At the accessibility sizes the line may wrap and stays one text. */
@Composable
private fun CountingLine(text: String, identifier: String) {
    val count = number.find(text)
    if (count == null || LocalDynamicTypeSize.current.isAccessibilitySize) return Line(text, identifier)
    val piece = @Composable { words: String ->
        if (words.isNotEmpty()) Text(words.replace(' ', '\u00A0'), font = HLTextRole.footnote.font.monospacedDigit(), foregroundStyle = HLTextRole.footnote.color, lineLimit = 1)
    }
    Row(
        Modifier.clearAndSetSemantics {
            testTag = identifier
            this.text = AnnotatedString(text)
        },
    ) {
        piece(text.substring(0, count.range.first))
        HlNumericChange(count.value, countsDown = true, fade = tween(250, easing = EaseOut), slide = tween(250, easing = EaseOut)) { piece(it) }
        piece(text.substring(count.range.last + 1))
    }
}

@Composable
private fun Line(text: String, identifier: String) =
    Text(text, Modifier.testTag(identifier), HLTextRole.footnote.font.monospacedDigit(), HLTextRole.footnote.color, multilineTextAlignment = TextAlign.Center)

// inlined: font hlCaption 0 of 1: HLTextRole.footnote is the same style
