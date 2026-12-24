package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** `.hlAcknowledgeAlert(…)`: something that has to be read once. One answer, "OK". */
@Composable
fun HlAcknowledgeAlert(title: String, isPresented: Boolean, onDismiss: () -> Unit, message: String? = null) =
    Alert(title, isPresented, onDismiss, listOf(AlertButton(localizedString("OK"), ButtonRole.cancel, HLAcknowledgeAlert.identifier)), message)

/** The same about one value: an error, a count. The caller sets it to null in [onDismiss]. */
@Composable
fun <Item : Any> HlAcknowledgeAlert(title: String, item: Item?, onDismiss: () -> Unit, message: @Composable (Item) -> String) {
    // The words outlast the state for the moment the alert goes away.
    var shown by remember { mutableStateOf(item) }
    if (item != null) shown = item
    HlAcknowledgeAlert(title, isPresented = item != null, onDismiss, shown?.let { message(it) })
}

object HLAcknowledgeAlert {
    const val identifier = "hlAcknowledgeAlert.ok"
}

// inlined: HLAcknowledgeItemAlert, onAcknowledge: the second function, and onDismiss
// omitted: alert 1 of 2: the one about a value shows the other one
