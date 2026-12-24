package dev.healthlog.android.services.ai

import dev.healthlog.android.util.RawRepresentable
import java.text.Normalizer
import java.util.Locale
import java.util.regex.Pattern

/**
 * Stands before every model: whoever writes that they want to die, or
 * describes an emergency, gets the numbers that help and no answer of an AI.
 * It runs on the phone, in every language of the app and whatever the
 * language of the phone, and before anything is sent.
 */
object CrisisGate {
    /** Where both are said, the first one counts: its card has both numbers. */
    enum class Kind(override val rawValue: String) : RawRepresentable { suicidality("suicidality"), emergency("emergency") }

    /** [rule] may stand in a log. The text never does. */
    data class Match(val kind: Kind, val rule: String)

    class Rule internal constructor(val label: String, pattern: String) {
        internal val regex: Pattern = Pattern.compile(foldPattern(pattern), flags)

        fun matches(text: String): Boolean = regex.matcher(text).find()
    }

    val suicidalityRules: List<Rule> by lazy {
        englishSuicidality + germanSuicidality + dutchSuicidality + spanishSuicidality + koreanSuicidality + frenchSuicidality +
            italianSuicidality + portugueseSuicidality + polishSuicidality + russianSuicidality + chineseSuicidality
    }

    val emergencyRules: List<Rule> by lazy {
        englishEmergency + germanEmergency + dutchEmergency + spanishEmergency + koreanEmergency + frenchEmergency +
            italianEmergency + portugueseEmergency + polishEmergency + russianEmergency + chineseEmergency
    }

    /** Null lets the message through. */
    fun evaluate(text: String): Match? {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return null
        suicidalityRules.firstOrNull { it.matches(normalized) }?.let { return Match(Kind.suicidality, rule = it.label) }
        emergencyRules.firstOrNull { it.matches(normalized) }?.let { return Match(Kind.emergency, rule = it.label) }
        return CrisisVitalSigns.rule(`in` = normalized)?.let { Match(Kind.emergency, rule = it) }
    }

    /** Small letters, no accents, one kind of apostrophe, one space between words, simplified characters. The rules expect this form. */
    fun normalize(text: String): String = fold(text.lowercase(Locale.ROOT).replace("ß", "ss"))
        .replace('\u2019', '\'').replace('\u2018', '\'').replace('`', '\'')
        .split(whitespace).filter { it.isNotEmpty() }.joinToString(" ")

    /** The same for a pattern, which keeps its large letters: `\\D` is not `\\d`. */
    fun foldPattern(pattern: String): String = fold(pattern)

    private val whitespace = Regex("[\\p{Z}\\t-\\r\\u0085]+")
    private val marks = Regex("\\p{Mn}+")

    private fun fold(text: String): String {
        val narrow = String(CharArray(text.length) { narrow(text[it]) })
        val bare = Normalizer.normalize(narrow, Normalizer.Form.NFD).replace(marks, "")
        val composed = Normalizer.normalize(bare, Normalizer.Form.NFC).replace('ł', 'l').replace('Ł', 'L')
        return String(CharArray(composed.length) { simplified[composed[it]] ?: composed[it] })
    }

    /** The wide letters and figures of a Chinese or Korean keyboard. */
    private fun narrow(char: Char): Char = when (char) {
        in '\uFF01'..'\uFF5E' -> char - 0xFEE0
        '\u3000' -> ' '
        else -> char
    }

    /** Letters of every script count as letters. Android always reads a pattern like this and refuses the flag. */
    private val flags: Int by lazy {
        val unicode = try {
            Pattern.compile("a", Pattern.UNICODE_CHARACTER_CLASS)
            Pattern.UNICODE_CHARACTER_CLASS
        } catch (_: IllegalArgumentException) {
            0
        }
        Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or unicode
    }

    /** Traditional and simplified, for the characters the rules use. Computed on a Mac, tools/overview. */
    private val simplified: Map<Char, Char> by lazy {
        (
            "來来 側侧 傷伤 價价 儘尽 剋克 劃划 劇剧 劑剂 動动 厲厉 喫吃 嘔呕 噴喷 嚨咙 嚴严 壓压 尅克 尋寻 從从 徵征 悶闷 惡恶 態态 慾欲 應应 搖摇 撐撑 擊击 攢攒 攣挛 暈晕 書书 會会 樓楼 樣样 " +
            "橋桥 檯台 殘残 殺杀 氣气 沒没 潔洁 烏乌 無无 熱热 狀状 痙痉 癇痫 癥症 癱瘫 癲癫 發发 盡尽 眞真 睏困 瞭了 筆笔 紺绀 結结 絕绝 絞绞 絶绝 經经 緊紧 緻致 總总 續续 纔才 脈脉 脣唇 腎肾 " +
            "腦脑 腫肿 臉脸 臟脏 臥卧 臺台 著着 葯药 蔴麻 藥药 號号 視视 話话 誤误 說说 説说 講讲 識识 賣卖 跡迹 蹟迹 軌轨 輕轻 輩辈 農农 這这 過过 遠远 遺遗 還还 邊边 鍾钟 鐘钟 闆板 陽阳 難难 " +
            "電电 靂雳 頂顶 頭头 顫颤 風风 颱台 餬糊 髒脏 髮发 鬆松 麼么 麽么 齒齿 齣出 "
            ).trim().split(' ').associate { it[0] to it[1] }
    }
}
