package dev.healthlog.android.stores

import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.QuestionnaireWording
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.KnownServerVersion

/** The first server that stores which text was answered. */
internal const val englishOriginalMinimumServerVersion = "1.46.0"

/** The text of the running check-in. */
val MentalHealthStore.activeWording: QuestionnaireWording?
    get() = activeInstrument.wording(`in` = activeWordingLanguage) ?: activeInstrument.wording(`in` = AppLanguage.en)

/** The language of [activeWording], also for the voice that reads it: English where the server has no other text. */
val MentalHealthStore.activeWordingLanguage: AppLanguage
    get() = if (showsEnglishOriginal && translationIsUnvalidated || activeInstrument.wording(`in` = language) == null) AppLanguage.en else language

/** HealthLog translated it itself, and the page says so. */
val MentalHealthStore.translationIsUnvalidated: Boolean
    get() = activeInstrument.wording(`in` = language)?.validated == false

fun MentalHealthStore.toggleEnglishOriginal() {
    showsEnglishOriginal = translationIsUnvalidated && !showsEnglishOriginal
}

/** What the server will say about the text, decided the same way. */
internal val MentalHealthStore.presentedWording: AssessmentWording
    get() = presentedWording(activeInstrument)

internal fun MentalHealthStore.presentedWording(`for`: MentalHealthInstrument): AssessmentWording {
    if (language == AppLanguage.en) return AssessmentWording.validated
    // Without a text of the language the English one was shown, as in Chinese.
    val own = `for`.wording(`in` = language) ?: return AssessmentWording.originalEn
    return if (own.validated) AssessmentWording.validated else if (showsEnglishOriginal) AssessmentWording.originalEn else AssessmentWording.unvalidatedTranslation
}

/** Null keeps it out of the request: an older server does not know the field. */
internal fun MentalHealthStore.englishOriginalField(): Boolean? = true.takeIf {
    showsEnglishOriginal && translationIsUnvalidated && language != AppLanguage.en &&
        KnownServerVersion.isAtLeast(englishOriginalMinimumServerVersion, defaults = serverDefaults)
}
