package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ContextMenu
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteMenuItem
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Menu
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberDeleteMenuEntry
import dev.healthlog.android.models.Visit
import dev.healthlog.android.models.VisitQuestion
import dev.healthlog.android.models.VisitQuestionEdit
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.repositories.UnsentVisitQuestion
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

object VisitQuestionsCard {
    /**
     * A visit ahead takes questions; afterwards the list stays readable, but an
     * empty one says nothing. Null was read without them and shows no card, or an
     * empty list would pass for the whole. A question that was never saved keeps
     * the card.
     */
    fun isShown(visit: Visit, canEdit: Boolean, hasUnsaved: Boolean = false, isOpen: Boolean): Boolean {
        val questions = visit.questions
        return isOpen && questions != null && (questions.isNotEmpty() || hasUnsaved || isWritable(visit, canEdit))
    }

    fun isWritable(visit: Visit, canEdit: Boolean): Boolean = canEdit && VisitQuestionsContract.isWritable(visit.status)
}

/** The person's own questions for a booked visit: a list to tick off in the consulting room, with a line to add one at its end. */
@Composable
fun VisitQuestionsCard(store: VisitsStore, visit: Visit, canEdit: Boolean) {
    LaunchedEffect(visit.id) { store.followQuestions(visit.id) }
    val isWritable = VisitQuestionsCard.isWritable(visit, canEdit)
    val questions = visit.questions.orEmpty()
    val draft = store.questionDraft(visit.id)
    HLSectionHeader(localizedString("visits.questions.title"), rank = HLSectionRank.area)
    HLCard(modifier = Modifier.testTag("visits.detail.questions"), layout = HLCardLayout.rows) {
        for (question in questions) QuestionRow(question, isWritable, visit.id, store)
        for (question in store.refusedQuestions(visit.id)) key(question.id) { RefusedRow(question, isWritable, visit.id, store) }
        // What was typed stays readable, also when the visit was closed meanwhile.
        if (draft.isNotEmpty() || isWritable && questions.size < VisitQuestionsContract.limit) AddRow(draft, visit.id, store)
    }
}

/** One still on its way has no id and waits for its answer. */
@Composable
private fun QuestionRow(question: VisitQuestion, isWritable: Boolean, visitID: String, store: VisitsStore) {
    val id = question.id
    val row = @Composable { enabled: Boolean, tick: () -> Unit ->
        HLChoiceRow(question.text, modifier = Modifier.testTag("visits.questions.row"), isSelected = question.done, mode = HLChoiceRow.Mode.multiple, enabled = enabled, action = tick)
    }
    if (!isWritable || id == null) return row(false) {}
    val entry = rememberDeleteMenuEntry(HLDeleteAction.undoable { store.editQuestions(VisitQuestionEdit.Remove(id), visitID) })
    ContextMenu({ HLDeleteMenuItem(entry) }) { row(true) { Task { store.editQuestions(VisitQuestionEdit.Tick(id, !question.done), visitID) } } }
}

/** One the server did not take. A tap opens its choices, which nobody would look for behind a long press. */
@Composable
private fun RefusedRow(question: UnsentVisitQuestion, isWritable: Boolean, visitID: String, store: VisitsStore) {
    val text = (question.edit as? VisitQuestionEdit.Add)?.text ?: return
    val entry = rememberDeleteMenuEntry(HLDeleteAction.undoable { store.discard(question, visitID) })
    Menu(
        {
            if (isWritable) {
                Button(localized("settings.hkdiag.held_resend"), "arrow.clockwise") { Task { store.sendAgain(question, visitID) } }
                Divider()
            }
            HLDeleteMenuItem(entry)
        },
        Modifier.testTag("visits.questions.refused"),
    ) { HLRow(text, detail = localizedString("med.action_not_saved.title")) }
}

/** The field stays open for the next question. One that could be kept nowhere comes back into it, before what was typed since. */
@Composable
private fun AddRow(draft: String, visitID: String, store: VisitsStore) {
    val add = {
        VisitQuestionsContract.trimmed(draft)?.let { question ->
            store.setQuestionDraft("", visitID)
            Task {
                if (!store.editQuestions(VisitQuestionEdit.Add(question), visitID)) {
                    val since = store.questionDraft(visitID)
                    store.setQuestionDraft(if (since.isEmpty()) question else "$question $since", visitID)
                }
            }
        }
        Unit
    }
    Box(Modifier.fillMaxWidth().heightIn(min = HLLayout.rowMinHeight), Alignment.CenterStart) {
        TextField(
            localizedString("visits.questions.add"), draft, { store.setQuestionDraft(it, visitID) }, Modifier.testTag("visits.questions.add"),
            font = HLTextRole.rowTitle.font, foregroundStyle = HLTextRole.rowTitle.color,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
        )
    }
}

// inlined: isTyping: Android keeps the keyboard of a field whose Done has an action
// inlined: hlText, role rowTitle 0 of 1: the row title of HLRow
