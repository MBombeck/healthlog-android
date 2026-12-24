package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect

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

// omitted: HLUnsavedChangesKey, defaultValue, reduce: tells a list beside the page on an iPad to ask first
