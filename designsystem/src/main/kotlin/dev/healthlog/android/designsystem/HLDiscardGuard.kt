package dev.healthlog.android.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

object HLDiscardGuard {
    /** A link from outside closes a form that holds nothing yet; one with unsaved input stays. */
    fun closesForDeepLink(isDirty: Boolean, isSaving: Boolean): Boolean = !isDirty && !isSaving
}

/**
 * `.hlDiscardGuard(…)`: the guard of every editor sheet. With unsaved input or a
 * save under way the sheet cannot be dragged away, and leaving asks first.
 */
@Composable
fun HlDiscardGuard(isDirty: Boolean, isPresented: Boolean, onDismissQuestion: () -> Unit, isSaving: Boolean = false, onDiscard: () -> Unit) {
    val sheet = LocalHLSheetHost.current
    SideEffect { sheet?.interactiveDismissDisabled = isDirty || isSaving }
    HlDiscardQuestion(if (isPresented) Unit else null, onDismissQuestion) { onDiscard() }
}

/** The question alone, for a form that stays and fills itself with something else: with the day in [presenting], say. */
@Composable
fun <Item : Any> HlDiscardQuestion(presenting: Item?, onDismiss: () -> Unit, onDiscard: (Item) -> Unit) = HlConfirmDestructive(
    title = localizedString("form.discard.confirm.title"),
    presenting = presenting,
    onDismiss = onDismiss,
    confirm = localizedString("form.discard.confirm.discard"),
    message = { localizedString("form.discard.confirm.message") },
    cancel = localizedString("form.discard.confirm.keep"),
    action = onDiscard,
)

/**
 * The way back of a page on a stack that holds input: the arrow and the gesture
 * ask first while [isDirty]. iOS puts the cross of a sheet in the place of the
 * arrow; on Android back is also a gesture, so both stay and both ask. A page
 * whose check mark comes with the first change passes that [action] instead.
 */
@Composable
fun rememberAskingBack(action: HLSheetAction, onBack: () -> Unit): () -> Unit = rememberAskingBack(isDirty = action.confirmLabel != null && action.isEnabled, onBack)

@Composable
fun rememberAskingBack(isDirty: Boolean, onBack: () -> Unit): () -> Unit {
    var asks by remember { mutableStateOf(false) }
    BackHandler(enabled = isDirty) { asks = true }
    HlDiscardQuestion(if (asks) Unit else null, { asks = false }) { onBack() }
    return { if (isDirty) asks = true else onBack() }
}

// omitted: HLUnsavedChangesKey, defaultValue, reduce: tells a list beside the page on an iPad to ask first
