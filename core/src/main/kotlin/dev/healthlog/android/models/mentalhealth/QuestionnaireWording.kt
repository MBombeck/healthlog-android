package dev.healthlog.android.models.mentalhealth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.util.AppLanguage
import kotlinx.serialization.Serializable

/** The words of one questionnaire in one language, exactly as the server keeps them. */
@Serializable
data class QuestionnaireWording(
    /** A published translation, or the original. Otherwise it is HealthLog's own. */
    val validated: Boolean,
    val source: String? = null,
    /** Whose the questionnaire is, always in English. Null from a server that does not say it yet. */
    val attribution: String? = null,
    /** By the ids of [MentalHealthInstrument.stemIDs]. */
    val stems: Map<String, String>,
    val items: List<String>,
    /** The answers, by scale and value. */
    val anchors: Map<String, Map<String, String>>,
    val functional: Functional? = null,
) {
    @Serializable
    data class Functional(val title: String, val anchors: Map<String, String>) {
        fun anchor(value: Int): String? = anchors["$value"]
    }

    fun stem(id: String?): String? = stems[id]

    fun item(index: Int): String? = items.getOrNull(index)

    fun anchor(group: String, value: Int): String? = anchors[group]?.get("$value")
}

/** Every questionnaire in one language. */
@Serializable
data class QuestionnaireWordingFile(val language: String, val instruments: Map<String, QuestionnaireWording>)

/**
 * The questionnaires the server gave this process. iOS brings them along as
 * files; two of them may only be used without charge, so this app carries none
 * of them and asks the person's own server.
 */
object QuestionnaireWordingCatalog {
    /** Compose state: a page that waits for the words draws again when they are there. */
    private var files: Map<AppLanguage, QuestionnaireWordingFile> by mutableStateOf(emptyMap())

    /** Leaves out an answer in another language than the one that was asked for. */
    fun adopt(file: QuestionnaireWordingFile, language: AppLanguage) {
        if (file.language == language.serverCode) files = files + (language to file)
    }

    /** Another server may keep other words. */
    fun forget() {
        files = emptyMap()
    }

    fun has(language: AppLanguage): Boolean = language in files

    fun wording(`for`: MentalHealthInstrument, language: AppLanguage): QuestionnaireWording? = files[language]?.instruments?.get(`for`.rawValue)
}
// omitted: loadAll, load, resourceName, serverRef, serverCommit: reads the files iOS brings along; here the server answers, see QuestionnaireWordingRepository
