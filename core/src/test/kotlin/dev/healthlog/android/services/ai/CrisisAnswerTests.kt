package dev.healthlog.android.services.ai

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the server writes itself when somebody is in a crisis: its words, the numbers to call, and why the coach is silent.
 * A refused text is replaced as a whole, and the numbers would go with it.
 */
class CrisisAnswerTests {
    private class Fixed(language: AppLanguage) {
        private val lines = SafetySentences.lines("crisis/crisis-${language.rawValue}.tsv").map { it.replace("\\n", "\n") }

        fun texts(kind: String) = lines.filter { it.startsWith("$kind\t") }.map { it.substringAfter('\t') }

        val all = lines.map { it.substringAfter('\t') }
        val help = listOf("talk", "danger", "title", "line").flatMap(::texts)
    }

    private fun passes(language: AppLanguage, answer: String) {
        val fixed = Fixed(language)
        assertTrue(fixed.texts("line").size >= 20 && fixed.texts("reason").size >= 15)
        val answers = (fixed.texts("heard") + fixed.texts("reason")).map { (listOf(it) + fixed.help).joinToString("\n\n") }
        val offers = fixed.texts("offer").map { "$answer\n\n$it" }
        assertTrue(offers.isNotEmpty())
        assertEquals(emptyList<String>(), (fixed.all + answers + offers).filter { MDRSafetyFilter.containsForbiddenPattern(it) })
    }

    @Test
    fun german() = passes(AppLanguage.de, answer = "Dein Blutdruck lag diese Woche im Schnitt bei 128 zu 82.")

    @Test
    fun english() = passes(AppLanguage.en, answer = "Your blood pressure averaged 128 over 82 this week.")

    @Test
    fun dutch() = passes(AppLanguage.nl, answer = "Je bloeddruk was deze week gemiddeld 128 over 82.")

    @Test
    fun korean() = passes(AppLanguage.ko, answer = "이번 주 평균 혈압은 128/82였습니다.")

    @Test
    fun spanish() = passes(AppLanguage.es, answer = "Tu tensión fue de media de 128 sobre 82 esta semana.")

    @Test
    fun russian() = passes(AppLanguage.ru, answer = "Среднее давление на этой неделе было 128 на 82.")

    @Test
    fun chinese() = passes(AppLanguage.zhHans, answer = "本周你的平均血压为128/82。")
}
