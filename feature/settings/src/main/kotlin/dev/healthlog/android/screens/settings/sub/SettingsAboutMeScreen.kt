package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlConfirmBar
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberAskingBack
import dev.healthlog.android.screens.settings.CenteredProgress
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CoachAboutMeStore
import dev.healthlog.android.util.Task

/** What the coach is told about the person, in their own words, and what it would still like to ask. */
@Composable
fun SettingsAboutMeScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.coachAboutMeStore
    // Read anew each time, unless something typed still waits to be saved.
    LaunchedEffect(store) { if (!store.didLoad || !store.hasChanges) store.load() }
    val save = SettingsAboutMeScreen.saveAction(store)
    HLNavigationPage(
        rememberAskingBack(save, onBack), title = localizedString("coachContext.title"),
        trailing = { HlConfirmBar(save, "settings.aboutMe.save", hidesUntilChanged = true) },
    ) {
        HLPage {
            when {
                store.didLoad -> Form(store)
                store.loadFailed -> HlStateFreeArea { HLErrorState({ store.load() }, message = localizedString("Could not load your data.")) }
                else -> HlStateFreeArea { CenteredProgress() }
            }
        }
    }
}

object SettingsAboutMeScreen {
    /** The page goes back once it is saved, unless the server answered with questions. */
    internal fun saveAction(store: CoachAboutMeStore): HLSheetAction = if (!store.didLoad) {
        HLSheetAction.none
    } else {
        HLSheetAction.save(isEnabled = store.hasChanges && !store.isSaving && !overCap(store)) {
            store.save()
            store.saveOutcome == CoachAboutMeStore.SaveOutcome.saved && store.pendingQuestions.isEmpty()
        }
    }

    internal fun overCap(store: CoachAboutMeStore): Boolean =
        length(store.aboutMe) > store.maxChars || listOf(store.conditions, store.allergies, store.coachFocus).any { length(it) > store.fieldMaxChars }

    internal fun canRemember(answer: String, cap: Int): Boolean = answer.isNotBlank() && length(answer) <= cap

    /** As a person counts: an emoji is one. */
    internal fun length(text: String): Int = text.codePointCount(0, text.length)
}

@Composable
private fun Form(store: CoachAboutMeStore) {
    HLCard(
        localizedString("About you"),
        footer = localizedString("What you write here is sent to your HealthLog server, stored encrypted, and shared with the coach assistant."),
    ) { Field(store.aboutMe, { store.aboutMe = it }, localizedString("Describe yourself…"), store.maxChars, 3..8, "settings.aboutMe.aboutYou", store) }
    HLCard(localizedString("Conditions")) {
        Field(store.conditions, { store.conditions = it }, localizedString("Chronic conditions"), store.fieldMaxChars, 1..4, "settings.aboutMe.conditions", store)
    }
    HLCard(localizedString("Allergies & intolerances")) {
        Field(store.allergies, { store.allergies = it }, localizedString("Allergies or intolerances"), store.fieldMaxChars, 1..4, "settings.aboutMe.allergies", store)
    }
    HLCard(localizedString("Coach focus")) {
        Field(store.coachFocus, { store.coachFocus = it }, localizedString("What the coach should focus on"), store.fieldMaxChars, 1..4, "settings.aboutMe.coachFocus", store)
    }
    SaveSection(store)
    if (store.pendingQuestions.isNotEmpty() || store.questionOutcome != CoachAboutMeStore.QuestionActionOutcome.idle) QuestionsCard(store)
}

@Composable
private fun Field(text: String, onChange: (String) -> Unit, prompt: String, cap: Int, lines: IntRange, identifier: String, store: CoachAboutMeStore) =
    CountedField(text, { store.clearSaveOutcome(); onChange(it) }, prompt, cap, lines, identifier)

/** A field of several lines over its counter, which turns red past what the server takes. */
@Composable
private fun CountedField(text: String, onChange: (String) -> Unit, prompt: String, cap: Int, lines: IntRange, identifier: String) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xxs), Alignment.End) {
        TextField(prompt, text, onChange, Modifier.testTag(identifier), Font.hlBody, HLText.primary, growsVertically = true, minLines = lines.first, maxLines = lines.last)
        val count = SettingsAboutMeScreen.length(text)
        Text("$count/$cap", Modifier.clearAndSetSemantics {}, Font.hlCaption2.monospacedDigit(), if (count > cap) HLColor.statusBad else HLText.tertiary)
    }

/** What the last save did, under the fields it saved. */
@Composable
private fun SaveSection(store: CoachAboutMeStore) = when (store.saveOutcome) {
    CoachAboutMeStore.SaveOutcome.idle -> Unit
    CoachAboutMeStore.SaveOutcome.saved -> Label(localizedString("Saved"), "checkmark.circle.fill", font = HLTextRole.note.font, foregroundStyle = HLColor.statusOK)
    CoachAboutMeStore.SaveOutcome.failed ->
        Label(localizedString("Could not save — please try again."), "exclamationmark.triangle.fill", font = HLTextRole.note.font, foregroundStyle = HLColor.statusBad)
    CoachAboutMeStore.SaveOutcome.conflict ->
        Label(localizedString("coachContext.save.conflict"), "arrow.triangle.2.circlepath", font = HLTextRole.footnote.font, foregroundStyle = HLTextRole.footnote.color)
}

/** What the coach would like to know. An answer joins the field it belongs to, a question put away does not come back. */
@Composable
private fun QuestionsCard(store: CoachAboutMeStore) {
    var answering by rememberSaveable { mutableStateOf<String?>(null) }
    HLCard(localizedString("coach.questions.title")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            for (question in store.pendingQuestions) key(question) { QuestionRow(question, store) { answering = question } }
            QuestionOutcomeNote(store)
        }
    }
    Sheet(answering, { answering = null }) { question -> AnswerSheet(question, store) }
}

@Composable
private fun QuestionRow(question: String, store: CoachAboutMeStore, onAnswer: () -> Unit) = Column(Modifier.padding(bottom = HLSpace.xs), Arrangement.spacedBy(HLSpace.sm)) {
    val isInFlight = question in store.inFlightQuestions
    Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Image("sparkles", font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLAccent.userBrandTint)
        Text(question, HLTextRole.prose, Modifier.weight(1f))
        if (isInFlight) ProgressView(controlSize = ControlSize.small)
    }
    HLSettingsActionRow(
        localizedString("coach.questions.answer"), HLSettingsActionRow.Presents.sheet,
        Modifier.testTag("settings.aboutMe.question.answer"), enabled = !isInFlight, action = onAnswer,
    )
    HLSettingsActionRow(
        localizedString("coach.questions.dismiss"), HLSettingsActionRow.Presents.confirm,
        Modifier.testTag("settings.aboutMe.question.dismiss"), labelTintOverride = HLText.secondary, enabled = !isInFlight,
    ) { Task { store.dismissQuestion(question) } }
}

@Composable
private fun QuestionOutcomeNote(store: CoachAboutMeStore) = when (store.questionOutcome) {
    CoachAboutMeStore.QuestionActionOutcome.idle -> Unit
    CoachAboutMeStore.QuestionActionOutcome.adopted ->
        Label(localizedString("coach.questions.adopted"), "checkmark.circle.fill", font = HLTextRole.note.font, foregroundStyle = HLColor.statusOK)
    CoachAboutMeStore.QuestionActionOutcome.dismissed ->
        Label(localizedString("coach.questions.dismissed"), "checkmark.circle", font = HLTextRole.note.font, foregroundStyle = HLTextRole.note.color)
    CoachAboutMeStore.QuestionActionOutcome.failed ->
        Label(localizedString("coach.questions.failed"), "exclamationmark.triangle.fill", font = HLTextRole.note.font, foregroundStyle = HLColor.statusBad)
}

@Composable
private fun AnswerSheet(question: String, store: CoachAboutMeStore) {
    var answer by rememberSaveable { mutableStateOf("") }
    HLSheetScaffold(
        localizedString("coach.questions.answer.title"),
        action = HLSheetAction.confirm(localizedString("coach.questions.remember"), isEnabled = SettingsAboutMeScreen.canRemember(answer, store.fieldMaxChars)) {
            val said = answer
            Task { store.adoptQuestion(question, answer = said) }
            true
        },
        isDirty = answer.isNotEmpty(),
    ) {
        HLPage {
            HLCard {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                    Text(question, HLTextRole.prose)
                    CountedField(answer, { answer = it }, localizedString("coach.questions.answer.prompt"), store.fieldMaxChars, 2..6, "settings.aboutMe.question.answerField")
                }
            }
        }
    }
}

// inlined: connectedBody, loadFailedState, answerField, answerDraft, AnsweringQuestion, answeringQuestion, ProgressView: the parts above
// inlined: hlConfirmBarOnceChanged: HlConfirmBar with hidesUntilChanged and rememberAskingBack
// inlined: HLLayout.pageMargin 0 of 1: HLPage
// inlined: HLSpace.xxs 1 of 2, font hlBody 1 of 2, font hlCaption2 1 of 2: CountedField draws both fields
