package dev.healthlog.android.designsystem

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/** The edit entry of a row: its words and what it opens. [title] is the row's own word where it names the thing ("Edit vaccination"). */
class HLRowEdit(val title: String, val perform: () -> Unit) {
    companion object {
        /** The sign beside the words, on the swipe and in the menu. */
        const val symbol = "pencil"
    }
}

/** The share entry of a row's menu: the system's share sheet for a link or a text the row already holds, or for a file it loads first. */
class HLRowShare(internal val open: (Context) -> Unit) {
    companion object {
        /** `ShareLink(item:)` for a link or a text. */
        fun text(text: String) = HLRowShare { it.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }

        // omitted: file: the page that holds the file loads it and opens the share sheet, HLRowShare { … }
    }
}

/**
 * `.hlRowActions(delete:edit:share:)`: a row's actions from one place. Delete and
 * edit stand on the trailing swipe; the long press opens the same with share:
 * edit, share, then delete at the foot, apart, as the system's menus order them.
 * One runner for both, so a confirmed deletion asks the same question from
 * either and never runs twice. For a screen reader the entries of the menu are
 * the actions of the row: [content] puts its modifier on the element that is read.
 */
@Composable
fun HlRowActions(delete: HLDeleteAction, edit: HLRowEdit? = null, share: HLRowShare? = null, content: @Composable (row: Modifier) -> Unit) {
    val runner = remember { HLDeleteRunner() }
    val context = LocalContext.current
    val shareTitle = localizedString("Share")
    val word = delete.wordText
    val isRunning = runner.isRunning
    val also = listOfNotNull(edit?.let { HLSwipeAction(it.title, HLRowEdit.symbol, action = it.perform) })
    // The menu brings the entries for the finger; for a screen reader they are the actions of the row itself.
    val spoken = also + listOfNotNull(share?.let { HLSwipeAction(shareTitle, HLTabHeaderAction.shareSymbol) { it.open(context) } })
    SwipeDelete(delete, also, runner, spoken) { row ->
        ContextMenu(
            speaksEntries = false,
            menu = {
                if (edit != null) Button(edit.title, HLRowEdit.symbol, action = edit.perform)
                if (share != null) Button(shareTitle, HLTabHeaderAction.shareSymbol) { share.open(context) }
                if (edit != null || share != null) Divider()
                Button(word, delete.symbol, ButtonRole.destructive, enabled = !isRunning) { runner.trigger(delete) }
            },
        ) { content(row) }
    }
    HLDeleteConfirmation(runner)
}
// omitted: link, deleteLabel, url: the entries of the menu, above
