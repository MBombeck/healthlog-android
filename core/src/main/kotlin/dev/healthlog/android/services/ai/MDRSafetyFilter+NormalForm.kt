package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.simplified
import java.text.Normalizer
import java.util.regex.Pattern

/** The longest run of digits and separators a rule needs. */
private const val longestNumber = 12
private val link = Pattern.compile("""!?\[([^\]\n]{1,200})\]\([^)\s]{0,400}\)""")
private val tag = Pattern.compile("""</?[A-Za-z][^<>\n]{0,80}>""")
private const val decoration = "*_`~#\"“”„‟«»‹›「」『』《》〈〉｢｣"
private const val apostrophes = "'’‘‚‛´"

/**
 * One form of a text, read by every rule of every language: compatibility
 * forms folded, links, tags, emphasis and quotation marks gone, one space
 * between words. A model that writes **Diabetes** says diabetes.
 */
internal fun MDRSafetyFilter.normalForm(of: String): String {
    var plain = of
    if ("](" in plain) plain = link.matcher(plain).replaceAll("$1")
    if ('<' in plain) plain = tag.matcher(plain).replaceAll("")
    plain = Normalizer.normalize(joinEllipses(plain), Normalizer.Form.NFKC)
    val scalars = plain.codePoints().filter { Character.getType(it) != Character.FORMAT.toInt() && decoration.indexOf(it.toChar()).let { at -> at < 0 || it > 0xFFFF } }.toArray()
    val form = StringBuilder()
    var pendingSpace = false
    var numberLength = 0
    scalars.forEachIndexed { index, scalar ->
        val isNumberPart = Character.isDigit(scalar) || scalar == '.'.code || scalar == ','.code
        numberLength = if (isNumberPart) numberLength + 1 else 0
        if (numberLength > longestNumber) return@forEachIndexed
        if (scalar <= 0xFFFF && scalar.toChar() in apostrophes) {
            if (index > 0 && index + 1 < scalars.size && Character.isAlphabetic(scalars[index - 1]) && Character.isAlphabetic(scalars[index + 1])) form.append('\'')
            return@forEachIndexed
        }
        if (scalar == '\n'.code || scalar == '\r'.code || scalar == 0x2028 || scalar == 0x2029) {
            form.append('\n')
            pendingSpace = false
            return@forEachIndexed
        }
        if (Character.isWhitespace(scalar) || Character.isSpaceChar(scalar) || scalar <= 0x7F && scalar.toChar() in "()[]{}|") {
            pendingSpace = true
            return@forEachIndexed
        }
        if (pendingSpace && form.isNotEmpty() && form.last() != '\n') form.append(' ')
        pendingSpace = false
        form.appendCodePoint(if (scalar == 0x2010) '-'.code else scalar)
    }
    return form.toString()
}

internal fun MDRSafetyFilter.chineseForm(of: String): String? = chineseForm(ofNormalForm = normalForm(of))

/** As the Chinese rules read it: simplified characters, no space beside one. Null without a Chinese character. */
@JvmName("chineseFormOfNormalForm")
internal fun chineseForm(ofNormalForm: String): String? {
    if (ofNormalForm.codePoints().noneMatch(Character::isIdeographic)) return null
    val chinese = StringBuilder()
    var pendingSpace = false
    for (scalar in simplified(ofNormalForm).codePoints().toArray()) {
        if (scalar == ' '.code) {
            pendingSpace = true
            continue
        }
        if (pendingSpace && chinese.isNotEmpty() && !Character.isIdeographic(chinese.codePointBefore(chinese.length)) && !Character.isIdeographic(scalar)) chinese.append(' ')
        pendingSpace = false
        when (scalar) {
            '\n'.code -> chinese.append('。')
            '妳'.code -> chinese.append('你')
            else -> chinese.appendCodePoint(scalar)
        }
    }
    return chinese.toString()
}

/** "Du hast … Diabetes" is one sentence, "Frag deinen Arzt … Du hast" are two. */
private fun joinEllipses(text: String): String {
    if ('…' !in text && ".." !in text) return text
    val joined = StringBuilder()
    var at = 0
    while (at < text.length) {
        if (text[at] != '…' && !text.startsWith("..", at)) {
            joined.append(text[at++])
            continue
        }
        while (at < text.length && text[at] in "…. ") at++
        while (joined.endsWith(' ')) joined.setLength(joined.length - 1)
        joined.append(if (at < text.length && text[at].isLowerCase()) " " else ". ")
    }
    return joined.toString()
}

// inlined: isLineBreak, replace: normalForm above
