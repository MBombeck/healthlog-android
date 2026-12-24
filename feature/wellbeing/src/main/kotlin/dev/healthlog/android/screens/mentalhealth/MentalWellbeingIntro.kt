package dev.healthlog.android.screens.mentalhealth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.color
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.QuestionnaireWording
import dev.healthlog.android.stores.MentalHealthStore
import dev.healthlog.android.stores.activeWording
import dev.healthlog.android.stores.activeWordingLanguage
import dev.healthlog.android.stores.toggleEnglishOriginal
import dev.healthlog.android.stores.translationIsUnvalidated
import dev.healthlog.android.util.AppLanguage

internal object MentalWellbeingIntro {
    /** What is said before the first question, in this order. */
    fun noteKeys(instrument: MentalHealthInstrument, translationIsUnvalidated: Boolean): List<String> = listOfNotNull(
        "mentalHealth.instrumentDescription.${instrument.keySegment}".takeIf { MentalWellbeingForm.stemPlacement(instrument) != MentalWellbeingForm.StemPlacement.introOnly },
        if (translationIsUnvalidated) "mentalHealth.wording.unvalidatedNote" else "mentalHealth.wording.originalNote",
        "mentalHealth.disclaimer",
        "mentalHealth.optInNote",
    )

    /** "Depression screening, 9 questions" */
    fun purposeKey(instrument: MentalHealthInstrument): String = "mentalHealth.instrumentSub.${instrument.keySegment}"

    fun identifier(forNoteKey: String): String = when (forNoteKey) {
        "mentalHealth.disclaimer" -> "mentalHealth.form.disclaimer"
        "mentalHealth.wording.originalNote", "mentalHealth.wording.unvalidatedNote" -> forNoteKey
        "mentalHealth.optInNote" -> "mentalHealth.intro.optInNote"
        else -> "mentalHealth.intro.period"
    }
}

/** The page before the questions: what it is for, whose words these are, and that it is no diagnosis. */
@Composable
fun MentalWellbeingIntro(store: MentalHealthStore) {
    val instrument = store.activeInstrument
    Column(Modifier.fillMaxWidth().testTag("mentalHealth.intro"), Arrangement.spacedBy(HLLayout.sectionGapBefore)) {
        Text(localizedString(MentalWellbeingIntro.purposeKey(instrument)), HLTextRole.pageSubtitle)
        HLCard {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                for (note in MentalWellbeingIntro.noteKeys(instrument, store.translationIsUnvalidated)) {
                    Text(localizedString(note), HLTextRole.prose, Modifier.fillMaxWidth().testTag(MentalWellbeingIntro.identifier(note)))
                }
                if (store.translationIsUnvalidated) MentalWellbeingWordingToggle(store)
            }
        }
        // One sentence for all questions is read once, here.
        val stem = instrument.stemIDs.firstOrNull()?.takeIf { MentalWellbeingForm.stemPlacement(instrument) == MentalWellbeingForm.StemPlacement.introOnly }
        if (store.activeWording?.stem(stem) != null) {
            WordingFade(store) { shown ->
                Text(
                    MentalHealthOptionPicker.spoken(shown.wording?.stem(stem).orEmpty(), shown.language), Modifier.testTag("mentalHealth.intro.stem"),
                    HLTextRole.prose.font.weight(Font.Weight.semibold), HLTextRole.prose.color,
                )
            }
        }
        HLButton(localizedString("mentalHealth.next"), Modifier.testTag("mentalHealth.intro.continue"), variant = HLButton.Variant.primary) { store.startQuestions() }
        MentalWellbeingAttribution(instrument)
    }
}

/** Between the translation and the English original. */
@Composable
internal fun MentalWellbeingWordingToggle(store: MentalHealthStore) = HLLinkButton(
    localizedString(if (store.showsEnglishOriginal) "mentalHealth.wording.showTranslation" else "mentalHealth.wording.showOriginal"),
    Modifier.testTag("mentalHealth.wording.toggle"),
    enabled = !store.isSubmitting,
) { store.toggleEnglishOriginal() }

/** The words of a questionnaire with the language they are in. */
internal data class SpokenWording(val wording: QuestionnaireWording?, val language: AppLanguage)

/**
 * The words of the running check-in. The other language fades in over the one
 * that leaves, which keeps its own words until it is gone. What brings its own
 * surface with it, a card with the answers, [covers] the old one instead, so
 * the surface does not grow pale on the way.
 */
@Composable
internal fun WordingFade(store: MentalHealthStore, covers: Boolean = false, content: @Composable (SpokenWording) -> Unit) {
    val fade = hlAnimation(tween<Float>(200, easing = EaseInOut))
    val leave = if (covers) hlAnimation(snap<Float>(delayMillis = 200)) else fade
    val grow = hlAnimation(tween<IntSize>(200, easing = EaseInOut))
    AnimatedContent(
        SpokenWording(store.activeWording, store.activeWordingLanguage),
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(leave) using SizeTransform(clip = false) { _, _ -> grow } },
        label = "wording",
    ) { content(it) }
}

/** Who made the questionnaire, in their own words, and where to read about it. */
@Composable
internal fun MentalWellbeingAttribution(instrument: MentalHealthInstrument) = Column(Modifier.fillMaxWidth()) {
    val preface = localizedString("mentalHealth.attribution.preface")
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(preface) }
            append(" ")
            append(instrument.attribution)
        },
        font = HLTextRole.footnote.font,
        foregroundStyle = HLTextRole.footnote.color,
    )
    HLSourcesLink(MedicalSourceTopic.MentalHealth(instrument.rawValue))
}

// inlined: introStem: in the page
// inlined: easeInOut 0.25: MentalWellbeingScreen.kt, which fades from this page to the questions
