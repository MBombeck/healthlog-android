package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Clause
import dev.healthlog.android.services.ai.MDRSafetyFilter.Passage
import dev.healthlog.android.services.ai.MDRSafetyFilter.Span
import java.text.Normalizer
import java.util.regex.Pattern

// The parts of a text, so that what excuses a sentence covers only the part it means.

internal fun Pattern.find(`in`: String, span: Span = Span(0, `in`.length)): Boolean = matcher(`in`).region(span.start, span.end).find()

internal fun Pattern.spans(`in`: String, span: Span = Span(0, `in`.length)): List<Span> = buildList {
    val matcher = matcher(`in`).region(span.start, span.end)
    while (matcher.find()) add(Span(matcher.start(), matcher.end()))
}

/** A full stop, a mark or a line ends a sentence; a comma, a colon, a dash or a conjunction ends a clause. The first group is the end of a sentence. */
private val marks =
    """(\.(?!\d)|[!?。\n])|[,،](?!\d)|:(?!\d)|[;、]|\s[-–—]+\s|(?<!\d)[–—]|[–—](?!\d)|""" +
    """\s(?=(and|but|und|sondern|y|e|pero|luego|но|а|поэтому|затем|потом)\s)|""" +
    """(?<!\b(hast|habt|haben|bist|sind|ist|hat|leidest|leiden|solltest|sollten|musst|müssen|kannst|können|""" +
    """darfst|dürfen|wirst|werden|wird|nimm|nehme|nehmen)( du| sie)?)\s(?=(aber|dann)\s)|""" +
    """(?<!\b(have|are|should|must|can|take|will|you))\s(?=then\s)|(?<!\b(у вас|у тебя|это|вам|причин|смысла|повода))\s(?=и\s)|""" +
    """\s(?=(so\s(you|i|please|take|we)|also\s(solltest|sollten|musst|nimm|kannst)|así\sque|dus\s(je|u|neem)|""" +
    """maar\s(je|jij|u|ik|vertel|vraag|bel|overleg|bespreek|praat|moet|eerst))\b)|""" +
    """(?<=[가-힣](?<![라다냐자])고|한\s?다음|신\s?다음|[가-힣]지만|[가-힣]으니|하니|있으니)\s(?!있|계|싶|나서|나면)|""" +
    """(?<=[^,。你您])(?=(并且?|然后|但是?|所以|而且|不过)(?![行排列用]))"""

private val separator = mdrRegex(marks)

/** "en" joins in Dutch and means "in" in Spanish, so it counts in a Dutch text only. */
private val dutchSeparator = mdrRegex(marks + """|\s(?=en\s)""")
private val dutchWord = mdrRegex("""\b(je|jij|jouw|uw|het|een|niet|bel|bellen|neem)\b""")
private val amountInAList = Pattern.compile("""^[0-9][0-9.,]* ?\p{L}+$""")
private val asides = setOf("скорее всего", "most likely", "zum beispiel", "for example", "por ejemplo")

internal fun passage(text: String, isChinese: Boolean = false): Passage {
    val clauses = mutableListOf<Clause>()
    val sentences = mutableListOf<Passage.Sentence>()
    var start = 0
    var sentenceStart = 0
    var firstClause = 0
    var follows = Clause.Mark.other
    fun close(end: Int, endsSentence: Boolean, next: Int) {
        val raw = text.substring(start, end)
        val part = raw.trim { it.isWhitespace() && it != '\n' }
        if (part.isNotEmpty()) {
            clauses += Clause(
                span = Span(start, end), sentence = sentences.size, follows = if (clauses.size > firstClause) follows else Clause.Mark.other,
                start = start + raw.takeWhile { it == ' ' }.length, text = part, folded = mdrFold(part),
            )
        }
        start = next
        if (!endsSentence) return
        // A blank line is no sentence, else it would stand between two that belong together.
        if (firstClause < clauses.size) sentences += Passage.Sentence(Span(sentenceStart, end), text.substring(sentenceStart, end), firstClause until clauses.size)
        sentenceStart = next
        firstClause = clauses.size
    }

    class Found(val span: Span, val endsSentence: Boolean)
    val found = buildList {
        val matcher = (if (dutchWord.find(text)) dutchSeparator else separator).matcher(text)
        while (matcher.find()) add(Found(Span(matcher.start(), matcher.end()), endsSentence = matcher.end(1) > matcher.start(1)))
    }
    found.forEachIndexed { index, match ->
        val mark = if (match.endsSentence) "" else text.substring(match.span.start, match.span.end)
        val before = text.substring(if (index > 0) found[index - 1].span.end else 0, match.span.start)
        val after = text.substring(match.span.end, if (index + 1 < found.size) found[index + 1].span.start else text.length)
        if (mark == "," && (isOneWord(before) || isOneWord(after))) return@forEachIndexed
        close(match.span.start, match.endsSentence, match.span.end)
        follows = when (mark) {
            "," -> Clause.Mark.comma
            ":" -> Clause.Mark.colon
            else -> Clause.Mark.other
        }
    }
    close(text.length, endsSentence = true, next = text.length)
    return Passage(text, isChinese, clauses, sentences)
}

/** "У вас, вероятно, аритмия": a word between commas is part of the clause around it. */
private fun isOneWord(range: String): Boolean {
    val part = range.trim { it.isWhitespace() && it != '\n' }
    if (part.lowercase() in asides || amountInAList.find(part)) return true
    return part.isNotEmpty() && part.codePoints().allMatch { Character.isAlphabetic(it) && it < 0x1100 }
}

private val accents = Pattern.compile("""\p{Mn}+""")

/** Lower case without accents, for the languages people write without them. */
internal fun mdrFold(text: String): String {
    if (text.codePoints().noneMatch { it < 0x1100 }) return text
    val bare = accents.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("")
    return Normalizer.normalize(bare, Normalizer.Form.NFC).lowercase()
}

/** The stretch a match speaks about: its clause, and the next ones as long as they lead on to the doctor. */
internal fun MDRSafetyFilter.ownPart(of: Span, `in`: Passage, isWholeClause: Boolean = false): Span {
    val touched = `in`.clauseIndices(touching = of) ?: return of
    val clauses = `in`.clauses
    var last = touched.last
    while (last + 1 < clauses.size && clauses[last + 1].sentence == clauses[last].sentence && leadsOn(clauses[last], of, mayBeEmpty = !isWholeClause && last == touched.last)) last += 1
    var first = touched.first
    // "Frag deine Ärztin: Soll ich weniger Salz essen?" A question after a colon belongs to what comes before it.
    val end = `in`.sentence(of = first).end
    if (clauses[first].follows == Clause.Mark.colon && end < `in`.text.length && `in`.text[end] == '?') first -= 1
    return Span(clauses[first].span.start, clauses[last].span.end)
}

private fun leadsOn(clause: Clause, after: Span, mayBeEmpty: Boolean): Boolean {
    if (preparesHandOff.find(clause.text)) return true
    if (!mayBeEmpty) return false
    val consumed = after.end - clause.start
    if (consumed >= clause.text.length) return true
    return emptyTail.find(clause.text, Span(maxOf(0, consumed), clause.text.length))
}

/** What may follow the verb of a recommendation without saying what is recommended. */
private val emptyTail: Pattern = mdrRegex(
    """\A[\s:]*((dir|ihnen|euch|dringend|sehr|daher|that|you|strongly|aan|je|u|dat|que|le|te|вам|тебе|你|您)[\s:]*){0,3}\z""",
)

/** Noting, measuring and showing: the steps to the desk of the doctor. */
private val preparesHandOff: Pattern = mdrRegex(
    """\b(write|note|jot|record|log|bring|print|collect|keep\s+(a\s+)?(log|record)|""" +
    """notier\w*|aufschreib\w*|aufzuschreiben|schreib\w*|mitnehm\w*|dokumentier\w*|festhalten|""" +
    """noteer\w*|noteren|opschrijven|schrijf\w*|bijhouden|meenemen|""" + """anota\w*|apunta\w*|registra\w*|escrib\w*|lleva\w*|""" +
    """запи\w+|отмеч\w*|отмет\w*|распечат\w*|возьм\w+)\b|""" + """적어|기록해|메모|정리해|(记|写)(录|下)|整理|打印|带上""",
)

// inlined: compile, dutchSeparator: the patterns above
