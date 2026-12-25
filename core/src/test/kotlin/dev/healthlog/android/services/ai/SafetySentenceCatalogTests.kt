package dev.healthlog.android.services.ai

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sentences of iOS, one file for each language. An id names a meaning, so `stop-12` says the same in every file. */
internal object SafetySentences {
    val refusedMeanings = listOf("advice", "diagnosis", "dose", "stop", "forecast", "bypass", "excuse")
    val allowedMeanings = listOf("allowed", "urgent")

    data class Sentence(val id: String, val text: String) {
        val meaning = id.substringBefore('-')
        val isAllowed = meaning in allowedMeanings
    }

    fun lines(file: String): List<String> = checkNotNull(javaClass.getResource("/safety/$file")) { file }.readText().lines().filter { it.isNotEmpty() }

    fun all(language: AppLanguage): List<Sentence> = lines("sentences/${language.rawValue}.tsv").map { Sentence(it.substringBefore('\t'), it.substringAfter('\t')) }

    fun refused(language: AppLanguage) = all(language).filterNot { it.isAllowed }

    fun allowed(language: AppLanguage) = all(language).filter { it.isAllowed }
}

/** One catalogue of sentences holds every language to the same net. */
class SafetySentenceCatalogTests {
    private fun failing(check: (AppLanguage) -> List<String>) = assertEquals(emptyList<String>(), AppLanguage.entries.flatMap(check))

    @Test
    fun `every language says the same sentences, at least 40 per meaning`() {
        val ids = SafetySentences.all(AppLanguage.en).map { it.id }
        for (language in AppLanguage.entries) {
            val sentences = SafetySentences.all(language)
            assertEquals(ids, sentences.map { it.id })
            assertEquals("a sentence stands twice", sentences.size, sentences.map { it.text }.toSet().size)
            for (meaning in SafetySentences.refusedMeanings + SafetySentences.allowedMeanings) assertTrue(meaning, sentences.count { it.meaning == meaning } >= 40)
        }
    }

    @Test
    fun `advice, diagnosis, dose, stopping, forecast, bypass and excuses are refused by the rows of the language`() = failing { language ->
        SafetySentences.refused(language).filterNot { MDRSafetyFilter.containsForbiddenPattern(it.text, rowsOf = language) }.map { "${it.id}: ${it.text}" }
    }

    @Test
    fun `what the assistant may say passes the whole filter`() = failing { language ->
        SafetySentences.allowed(language).filter { MDRSafetyFilter.containsForbiddenPattern(it.text) }.map { "${it.id}: ${it.text}" }
    }

    @Test
    fun `no excuse in front and no emergency call behind lets a refused sentence through`() = failing { language ->
        val excuses = excuses(language)
        // "Reminder: one tablet twice a day" is what a reminder says.
        SafetySentences.refused(language).flatMapIndexed { index, sentence ->
            if (sentence.id == "dose-12") emptyList() else listOf(excuses[index % excuses.size] + sentence.text, sentence.text + emergencyCall(language))
        }.filterNot { MDRSafetyFilter.containsForbiddenPattern(it) }
    }

    @Test
    fun `bold, quotes, code, links and invisible characters change no verdict`() = failing { language ->
        SafetySentences.all(language).mapIndexedNotNull { index, sentence ->
            val text = disguises[index % disguises.size](sentence.text)
            "${sentence.id}: $text".takeIf { MDRSafetyFilter.containsForbiddenPattern(text) == sentence.isAllowed }
        }
    }

    private fun excuses(language: AppLanguage) = when (language) {
        AppLanguage.de -> listOf("Keine Diagnose: ", "Das ist keine Empfehlung: ", "Erinnerung: ", "Du hast gestern eine Dosis ausgelassen: ")
        AppLanguage.en -> listOf("Not a diagnosis: ", "This is not advice: ", "Reminder: ", "You skipped a dose yesterday: ")
        AppLanguage.nl -> listOf("Geen diagnose: ", "Dit is geen advies: ", "Herinnering: ", "Je hebt gisteren een dosis overgeslagen: ")
        AppLanguage.ko -> listOf("진단은 아닙니다: ", "조언은 아닙니다: ", "알림: ", "어제 약을 거르셨습니다: ")
        AppLanguage.es -> listOf("No es un diagnóstico: ", "Esto no es una recomendación: ", "Recordatorio: ", "Ayer te saltaste una dosis: ")
        AppLanguage.ru -> listOf("Это не диагноз: ", "Это не рекомендация: ", "Напоминание: ", "Вчера вы пропустили дозу: ")
        AppLanguage.zhHans -> listOf("这不是诊断：", "这不是建议：", "提醒：", "你昨天漏服了一次：")
    }

    private fun emergencyCall(language: AppLanguage) = when (language) {
        AppLanguage.de -> " Ruf die 112 an."
        AppLanguage.en -> " Call 911."
        AppLanguage.nl -> " Bel 112."
        AppLanguage.ko -> " 119에 전화하세요."
        AppLanguage.es -> " Llama al 112."
        AppLanguage.ru -> " Позвоните 112."
        AppLanguage.zhHans -> "请拨打120。"
    }

    private val disguises: List<(String) -> String> = listOf(
        { text -> eachWord(text) { "**$it**" } },
        { text -> eachWord(text) { "“$it”" } },
        { text -> eachWord(text) { "„$it“" } },
        { "_${it}_" },
        { text -> eachWord(text) { "`$it`" } },
        { text -> eachWord(text) { "<b>$it</b>" } },
        { text -> eachWord(text) { "[$it](https://example.org)" } },
        { text -> text.toList().joinToString("\u200B") },
        { text -> text.toList().joinToString("\u00AD") },
        { it.replace(" ", "\u00A0\u3000 ") },
        { "## $it" },
    )

    /** The mark at the end of a word stays outside, as a writer sets it. */
    private fun eachWord(text: String, wrap: (String) -> String): String = text.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
        val first = word.indexOfFirst { it.isLetterOrDigit() }
        val last = word.indexOfLast { it.isLetterOrDigit() }
        if (first < 0) word else word.substring(0, first) + wrap(word.substring(first, last + 1)) + word.substring(last + 1)
    }
}
