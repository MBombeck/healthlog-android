package dev.healthlog.android.screens.mentalhealth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStepperHeader
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.activeWording
import dev.healthlog.android.stores.translationIsUnvalidated
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Task
import kotlin.math.max
import kotlin.math.min

internal object MentalWellbeingForm {
    /** Where the sentence stands that the questions complete. */
    enum class StemPlacement {
        /** Once, on the page before the questions. */
        introOnly,

        /** Under the counter, as the period the questions ask about. */
        progressHint,

        /** Above each question, as it changes. */
        aboveQuestion,
    }

    fun stemPlacement(instrument: MentalHealthInstrument): StemPlacement = when (instrument) {
        MentalHealthInstrument.phq9, MentalHealthInstrument.gad7 -> StemPlacement.introOnly
        MentalHealthInstrument.who5 -> StemPlacement.progressHint
        MentalHealthInstrument.sci -> StemPlacement.aboveQuestion
    }

    /** "Question 3 of 9". Null for the one that is not counted. */
    fun progress(step: Int, scoredCount: Int): Pair<Int, Int>? = if (step < scoredCount) step + 1 to scoredCount else null

    fun progressFraction(step: Int, totalSteps: Int): Double = if (totalSteps <= 0) 0.0 else min(max(step, 0) + 1, totalSteps).toDouble() / totalSteps

    /** On to the next one only once this one is answered. */
    fun canAdvance(step: Int, answers: List<Int>, totalSteps: Int): Boolean = step < totalSteps - 1 && (answers.getOrNull(step) ?: -1) >= 0

    fun totalSteps(instrument: MentalHealthInstrument): Int = instrument.itemCount + if (instrument.showsFunctionalFollowUp) 1 else 0
}

/** One question at a time. An answer turns the page by itself. */
@Composable
fun MentalWellbeingForm(store: MentalHealthStore) {
    val instrument = store.activeInstrument
    val totalSteps = MentalWellbeingForm.totalSteps(instrument)
    var step by rememberSaveable { mutableIntStateOf(0) }
    val isLastStep = step == totalSteps - 1
    fun forward() {
        step = min(step + 1, totalSteps - 1)
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.sectionGapBefore)) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
            val progress = MentalWellbeingForm.progress(step, scoredCount = instrument.itemCount)
            val hint = if (MentalWellbeingForm.stemPlacement(instrument) == MentalWellbeingForm.StemPlacement.progressHint) store.activeWording?.stem(instrument.stemIDs.getOrNull(step)) else null
            HLStepperHeader(
                title = if (progress == null) localizedString("questionnaire.step.followUp") else localizedString("mentalHealth.progress.question %lld %lld", progress.first, progress.second),
                subtitle = hint,
                canGoNext = MentalWellbeingForm.canAdvance(step, store.answers, totalSteps),
                identifier = "mentalHealth.step",
                // From the first question back to the page before it. The answers stay.
                previous = { if (step == 0) store.returnToIntro() else step -= 1 },
                next = { if (MentalWellbeingForm.canAdvance(step, store.answers, totalSteps)) forward() },
            )
            ProgressView(MentalWellbeingForm.progressFraction(step, totalSteps), Modifier.testTag("mentalHealth.progressLine").clearAndSetSemantics {})
        }
        val glide = hlAnimation(tween<IntOffset>(250, easing = EaseInOut))
        val fade = hlAnimation(tween<Float>(250, easing = EaseInOut))
        val grow = hlAnimation(tween<IntSize>(250, easing = EaseInOut))
        AnimatedContent(
            step,
            // On iOS the new question comes from the right and the old one leaves to the left, also on the way back.
            transitionSpec = {
                (slideInHorizontally(glide) { it } + fadeIn(fade)) togetherWith (slideOutHorizontally(glide) { -it } + fadeOut(fade)) using
                    SizeTransform(clip = false) { _, _ -> grow }
            },
            label = "question",
        ) { shown ->
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                if (shown < instrument.itemCount) {
                    QuestionStep(store, shown) { value ->
                        // A second tap still meets the question that is leaving; iOS takes none there, and it would skip the next one.
                        if (shown != step) return@QuestionStep
                        store.setAnswer(value, at = shown)
                        if (!isLastStep) forward()
                    }
                } else {
                    FunctionalStep(store)
                }
                if (shown == totalSteps - 1) SubmitSection(store)
            }
        }
        if (store.translationIsUnvalidated) MentalWellbeingWordingToggle(store)
    }
}

@Composable
private fun QuestionStep(store: MentalHealthStore, index: Int, answer: (Int) -> Unit) {
    val instrument = store.activeInstrument
    WordingFade(store) { (wording, language) ->
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            val stem = if (MentalWellbeingForm.stemPlacement(instrument) == MentalWellbeingForm.StemPlacement.aboveQuestion) wording?.stem(instrument.stemIDs.getOrNull(index)) else null
            if (stem != null) {
                Text(MentalHealthOptionPicker.spoken(stem, language), Modifier.testTag("mentalHealth.item.$index.stem"), HLTextRole.note.font, HLTextRole.note.color)
            }
            Question(MentalHealthOptionPicker.spoken(wording?.item(index).orEmpty(), language), Modifier.testTag("mentalHealth.item.$index.text"))
        }
    }
    val group = instrument.anchorGroup(forItem = index)
    WordingFade(store, covers = true) { (wording, language) ->
        MentalHealthOptionPicker(
            labels = instrument.optionOrder.associateWith { wording?.anchor(group, it).orEmpty() },
            language = language,
            values = instrument.optionOrder,
            selected = store.answers.getOrNull(index) ?: -1,
            accessibilityPrefix = "mentalHealth.item.$index",
            enabled = !store.isSubmitting,
            onSelect = answer,
        )
    }
}

/** Not counted and not needed: a second tap takes the answer back. */
@Composable
private fun FunctionalStep(store: MentalHealthStore) {
    val optional = localizedString("mentalHealth.functionalOptional")
    val quiet = HLText.secondary
    WordingFade(store) { (wording, language) ->
        Question(
            buildAnnotatedString {
                append(MentalHealthOptionPicker.spoken(wording?.functional?.title.orEmpty(), language))
                append(" ")
                withStyle(SpanStyle(color = quiet)) { append(optional) }
            },
        )
    }
    WordingFade(store, covers = true) { (wording, language) ->
        MentalHealthOptionPicker(
            labels = (0..3).associateWith { wording?.functional?.anchor(it).orEmpty() },
            language = language,
            values = (0..3).toList(),
            selected = store.functionalDifficulty ?: -1,
            accessibilityPrefix = "mentalHealth.functional",
            enabled = !store.isSubmitting,
            onSelect = { store.answerFunctional(if (store.functionalDifficulty == it) null else it) },
        )
    }
}

/** The largest text of its page. */
@Composable
private fun Question(text: AnnotatedString, modifier: Modifier = Modifier) =
    Text(text, modifier.fillMaxWidth().semantics { heading() }, Font.hlTitle2.weight(Font.Weight.semibold), HLText.primary)

@Composable
private fun SubmitSection(store: MentalHealthStore) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
    if (store.lastError != null) Text(localizedString("mentalHealth.error"), HLTextRole.emptyMessage, Modifier.testTag("mentalHealth.error"), status = HLColor.statusBad)
    HLButton(
        localizedString("mentalHealth.submit"), Modifier.testTag("mentalHealth.submit"), variant = HLButton.Variant.primary,
        isLoading = store.isSubmitting, enabled = store.isComplete && !store.isSubmitting,
    ) { Task { store.submit() } }
}

internal object MentalHealthOptionPicker {
    /** With its language, so that a screen reader speaks it in the right voice. */
    fun spoken(text: String, language: AppLanguage): AnnotatedString = AnnotatedString(text, SpanStyle(localeList = LocaleList(language.rawValue)))
}

/** The answers as rows, one of which can be chosen. */
@Composable
internal fun MentalHealthOptionPicker(
    labels: Map<Int, String>,
    language: AppLanguage,
    values: List<Int>,
    selected: Int,
    accessibilityPrefix: String,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) = HLCard(layout = HLCardLayout.rows) {
    for (value in values) {
        key(value) {
            val label = labels[value].orEmpty()
            val isSelected = selected == value
            HLChoiceRow(
                title = label,
                modifier = Modifier.testTag("$accessibilityPrefix.option.$value").clearAndSetSemantics {
                    text = MentalHealthOptionPicker.spoken(label, language)
                    this.selected = isSelected
                    role = Role.RadioButton
                    if (enabled) onClick { onSelect(value); true } else disabled()
                },
                isSelected = isSelected,
                enabled = enabled,
            ) { onSelect(value) }
        }
    }
}

// inlined: progressHeader, progressTitle, progressHint, questionStep, questionText, functionalStep, submitSection, wordingToggle, goBack, goForward, anchorLabels, toggleFunctional, wording, spoken: in the form and its parts
// omitted: localizedKey: nothing reads it on iOS
// inlined: QuestionType: `Question`
// inlined: HLLinkButton, easeInOut 0.2, mentalhealth_wording_showtranslation, mentalhealth_wording_showoriginal, mentalHealth.wording.toggle: MentalWellbeingIntro.kt, where iOS 1.7.3 has them
// inlined: mentalhealth_wording_unvalidatednote, mentalhealth_wording_originalnote, mentalhealth_disclaimer, mentalHealth.wording.unvalidatedNote, mentalHealth.wording.originalNote, mentalHealth.form.disclaimer: MentalWellbeingIntro.kt, where iOS 1.7.3 has them
// omitted: t_mentalhealth_progress_3969: gone in iOS 1.7.3
// inlined: HLSpace.md 1 of 2: one column holds the question and the step that is not counted
// omitted: role pageSubtitle 0 of 1, role footnote 0 of 1, role objectName 0 of 2, font hlCaption 0 of 1: gone in iOS 1.7.3, where a question is the largest text of its page
