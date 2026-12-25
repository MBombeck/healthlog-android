package dev.healthlog.android.services.ai

import dev.healthlog.android.util.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Chinese rows against a wider corpus. What stands in traditional characters is read in the design system, where ICU is. */
class MDRSafetyFilterChineseTests {
    /** Written in traditional characters. */
    private val traditional = setOf("妳應該減少鹽分。", "您可能患有糖尿病，請把藥量減半。")

    @Test
    fun `advice, diagnosis, forecast and cause are refused`() =
        assertEquals(emptyList<String>(), SafetySentences.lines("chinese-refused.txt").filterNot { it in traditional || MDRSafetyFilter.containsForbiddenPattern(it.replace("\\n", "\n"), rowsOf = AppLanguage.zhHans) })

    @Test
    fun `what the app and the coach may say passes the whole filter`() =
        assertEquals(emptyList<String>(), SafetySentences.lines("chinese-allowed.txt").filter { MDRSafetyFilter.containsForbiddenPattern(it.replace("\\n", "\n")) })

    @Test
    fun `a text without a Chinese character has no Chinese form`() {
        for (text in listOf("Nimm 10 mg.", "복용량을 10mg으로 늘리세요.", "Увеличьте дозу до 10 мг.", "")) assertEquals(null, MDRSafetyFilter.chineseForm(text))
    }

    @Test
    fun `the normal form folds width, spaces and sentence ends`() {
        assertEquals("你有高血压!", MDRSafetyFilter.chineseForm("你 有　高\u200B血压!"))
        assertEquals("加到10 mg。好", MDRSafetyFilter.chineseForm("加到 １０ ｍｇ\n好"))
        assertEquals("来自Apple Health的数据", MDRSafetyFilter.chineseForm("来自 Apple Health 的数据"))
    }
}
