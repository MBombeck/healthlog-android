package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

object HLConfirmDestructive {
    /** Where the call names none, so a test finds the answer anyway. */
    const val confirmIdentifier = "hlConfirmDestructive.confirm"
    const val cancelIdentifier = "hlConfirmDestructive.cancel"
}

/**
 * `.hlConfirmDestructive(…)`: the one form of every destructive question,
 * centred and without an anchor. The answer is destructive, the way out always
 * exists. The caller keeps its words, its state and its identifiers.
 */
@Composable
fun HlConfirmDestructive(
    title: String,
    isPresented: Boolean,
    onDismiss: () -> Unit,
    confirm: String,
    message: String? = null,
    confirmIdentifier: String = HLConfirmDestructive.confirmIdentifier,
    cancel: String = HLControlWord.cancel.text,
    cancelIdentifier: String = HLConfirmDestructive.cancelIdentifier,
    onCancel: () -> Unit = {},
    action: () -> Unit,
) = Alert(
    title,
    isPresented,
    onDismiss,
    listOf(AlertButton(confirm, ButtonRole.destructive, confirmIdentifier, action = action), AlertButton(cancel, ButtonRole.cancel, cancelIdentifier, action = onCancel)),
    message,
)

/** The same question about one object: the row that is deleted. Swift: `hlConfirmDestructive(_:presenting:)`. */
@Composable
fun <Item : Any> HlConfirmDestructive(
    title: String,
    presenting: Item?,
    onDismiss: () -> Unit,
    confirm: String,
    message: (@Composable (Item) -> String)? = null,
    confirmIdentifier: String = HLConfirmDestructive.confirmIdentifier,
    cancel: String = HLControlWord.cancel.text,
    cancelIdentifier: String = HLConfirmDestructive.cancelIdentifier,
    onCancel: () -> Unit = {},
    action: (Item) -> Unit,
) {
    // The words outlast the state for the moment the question goes away.
    var item by remember { mutableStateOf(presenting) }
    if (presenting != null) item = presenting
    HlConfirmDestructive(
        title, presenting != null, onDismiss, confirm, item?.let { value -> message?.invoke(value) }, confirmIdentifier, cancel, cancelIdentifier, onCancel,
    ) { item?.let(action) }
}

// omitted: t_cancel_1976: HLControlWord.cancel, the same word
