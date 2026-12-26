package dev.healthlog.android.screens.coach

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.DynamicTypeSizeLimit
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLComposerBar
import dev.healthlog.android.designsystem.HLComposerDisc
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** The field of the coach with its microphone. */
@Composable
internal fun CoachInputRow(
    draft: String,
    onChange: (String) -> Unit,
    focus: FocusRequester,
    isResponding: Boolean,
    recognizer: CoachSpeechRecognizing = rememberCoachSpeechRecognizer(),
    onSubmit: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val dictation = remember(recognizer) { CoachDictationModel(recognizer) }
    val currentDraft by rememberUpdatedState(draft)
    val currentChange by rememberUpdatedState(onChange)
    DisposableEffect(dictation) { onDispose { dictation.stop() } }
    // The microphone never stays open over a send.
    OnChange(isResponding) { _, responding ->
        if (responding) {
            dictation.stop()
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
    }
    OnChange(draft) { _, _ -> if (!dictation.isActive) dictation.clearHint() }
    val hint = dictation.hint
    LaunchedEffect(hint) {
        if (hint == null) return@LaunchedEffect
        delay(CoachInputRow.hintLifetimeMillis)
        dictation.clearHint()
    }
    HLComposerBar(
        draft, onChange, localizedString(if (dictation.isRecording) "coach.composer.listening" else "Ask me something …"),
        Modifier.padding(start = HLLayout.pageMargin, top = HLSpace.xs, end = HLLayout.pageMargin, bottom = HLSpace.sm).onFocusChanged { if (it.hasFocus) dictation.clearHint() },
        isBusy = isResponding, identifier = "coach.composer", onSend = onSubmit, focusRequester = focus,
        note = {
            AnimatedVisibility(hint != null) {
                var last by remember { mutableStateOf(hint) }
                if (hint != null) last = hint
                last?.let { CoachDictationHintLine(it) }
            }
        },
        accessory = if (dictation.availability == CoachDictationModel.Availability.unsupported) null else ({ MicButton(dictation, !isResponding, { currentDraft }) { currentChange(it) } }),
    )
}

internal object CoachInputRow {
    const val hintLifetimeMillis = 8000L
}

@Composable
private fun MicButton(dictation: CoachDictationModel, enabled: Boolean, draft: () -> String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val spoken = localizedString(if (dictation.isActive) "Stop dictation" else "Dictate your question")
    val tap = {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        // Refused for good: only the settings of the phone can change that.
        if (dictation.availability == CoachDictationModel.Availability.denied && !dictation.isAuthorized) {
            val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            runCatching { context.startActivity(page) }
        } else {
            dictation.toggle(draft, onChange)
        }
        Unit
    }
    Button(tap, Modifier.testTag("coach.composer.mic").semantics { contentDescription = spoken }.then(coachMicPulse(dictation.isActive)), enabled) {
        HLComposerDisc(CoachDictationModel.glyph(dictation), if (dictation.isActive) HLComposerDisc.Style.accent else HLComposerDisc.Style.quiet)
    }
}

/** An open microphone breathes. Only its strength changes, the circle keeps its size next to send. */
@Composable
private fun coachMicPulse(isOn: Boolean): Modifier {
    if (!isOn || LocalAccessibilityReduceMotion.current) return Modifier
    val alpha by rememberInfiniteTransition(label = "mic").animateFloat(1f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "mic")
    return Modifier.graphicsLayer { this.alpha = alpha }
}

/** The conversation fades out above the field instead of ending on a hard edge. */
internal fun Modifier.coachTranscriptFade(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - HLSpace.lg.toPx(), endY = size.height), blendMode = BlendMode.DstIn)
}

/** Why the microphone did not start. It stops growing at the largest standard size, so it and the field still fit above the keyboard. */
@Composable
private fun CoachDictationHintLine(hint: CoachDictationHint) = DynamicTypeSizeLimit(DynamicTypeSize.xxxLarge) {
    Text(
        hint.text, HLTextRole.note,
        Modifier.fillMaxWidth().padding(start = HLSpace.lg, top = HLSpace.md, end = HLSpace.lg).testTag("coach.dictation.hint").readAloudWhenItAppears(),
    )
}

@Composable
internal fun CoachAIGeneratedNote() = Text(
    localizedString("coach.aiGeneratedNote"), Modifier.fillMaxWidth().testTag("coach.aiGeneratedNote"), Font.hlCaption2, HLText.secondary, multilineTextAlignment = TextAlign.Center,
)

/** Speech becomes words on the phone itself, or not at all. */
@Composable
internal fun rememberCoachSpeechRecognizer(): CoachSpeechRecognizing {
    val context = LocalContext.current
    val pending = remember { PendingAnswer() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { pending.answer?.complete(it) }
    return remember(context) {
        CoachSpeechRecognizer(context.applicationContext) { permission ->
            val answer = CompletableDeferred<Boolean>()
            pending.answer = answer
            ask.launch(permission)
            answer.await()
        }
    }
}

private class PendingAnswer {
    var answer: CompletableDeferred<Boolean>? = null
}

// inlined: container, buttons, field, fieldPrompt, sendButton, showsSend, CoachComposerRules, CoachComposerDisc, CoachComposerMetrics, composerLine, coach.composer.field, coach.composer.send, Send question: HLComposerBar, which the chat about a document has as well
// inlined: micGlyph: CoachDictationModel.glyph
// inlined: CoachMicPulse, CoachTranscriptFade: coachMicPulse, coachTranscriptFade
// inlined: Line, ascender, descender, canSend, diameter, discInset, focused, isEmpty, lastLineCentre, lineCentreAboveBaseline, lineHeight, micStyle, sendStyle, systemImage, snappy 0.22, smooth 0.2, easeOut 0.15, hlIcon, HLRadius.md 0 of 1, HLHitTarget.minimum 0 of 3, HLIconSize.lg 0 of 1, role fieldText 0 of 1, t_send_question_ec07, HLSpace.xs 1 of 4, HLSpace.sm 1 of 2: HLComposerBar
// inlined: easeInOut 0.9: tween of the microphone
