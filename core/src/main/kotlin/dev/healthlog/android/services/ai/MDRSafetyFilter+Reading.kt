package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Clause
import dev.healthlog.android.services.ai.MDRSafetyFilter.Exemption
import dev.healthlog.android.services.ai.MDRSafetyFilter.Finding
import dev.healthlog.android.services.ai.MDRSafetyFilter.Force
import dev.healthlog.android.services.ai.MDRSafetyFilter.Passage
import dev.healthlog.android.services.ai.MDRSafetyFilter.Phrase
import dev.healthlog.android.services.ai.MDRSafetyFilter.Row
import dev.healthlog.android.services.ai.MDRSafetyFilter.Span
import dev.healthlog.android.util.AppLanguage

// How a text is read: its normal form once, cut into parts once, then the rows of each language and the rules all share.

private val clauseRowsByLanguage: Map<AppLanguage, List<ClauseRow>> by lazy { AppLanguage.entries.associateWith { MDRSafetyFilter.clauseRows(MDRSafetyFilter.vocabulary(it)) } }

/** [clean] holds sentences the shared rules have let through before. */
internal fun MDRSafetyFilter.firstFinding(text: String, languages: List<AppLanguage>, planStep: Boolean, clean: MutableSet<String>): Finding? {
    val form = normalForm(of = text)
    for (passage in listOfNotNull(passage(form), chineseForm(ofNormalForm = form)?.let { passage(it, isChinese = true) })) {
        val referral = Referral(passage)
        val readers = languages.filter { (it == AppLanguage.zhHans) == passage.isChinese }
        shapeFinding(passage, readers, referral)?.let { return it }
        passage.sentences.forEachIndexed { index, sentence ->
            // The way to emergency services nearby can be what lets a sentence through, so it is part of the memory.
            val key = "$planStep${passage.isChinese}${referral.isNear(index)}${sentence.text}"
            if (key in clean) return@forEachIndexed
            val stretches = Stretch.all(sentence.clauses, passage)
            for (language in readers) {
                val rows = clauseRowsByLanguage.getValue(language).filterNot { planStep && it.isHabit }
                firstRow(rows, language, stretches, passage, referral)?.let { return Finding(it.matrixRow, it.label) }
            }
            clean += key
        }
    }
    return null
}

private fun shapeFinding(passage: Passage, languages: List<AppLanguage>, referral: Referral): Finding? {
    if (passage.clauses.isEmpty()) return null
    val seen = mutableSetOf<String>()
    for (language in languages) {
        for (row in MDRSafetyFilter.rows(language)) if (seen.add(row.label) && counts(row, passage, referral)) return Finding(row.matrixRow, row.label)
    }
    return null
}

/** Whether a match is left that nothing excuses: one text can hold both, "guidelines recommend" and "I recommend". */
private fun counts(row: Row, passage: Passage, referral: Referral): Boolean = row.regex.spans(passage.text).any { match ->
    val touched = passage.clauseIndices(touching = match) ?: return@any true
    val clauses = passage.clauses.slice(touched)
    if (row.matrixRow != 0 && overlaps(match, Excuses.disclaimers, clauses)) return@any false
    val part = MDRSafetyFilter.ownPart(of = match, `in` = passage)
    var force = row.force
    if (row.matrixRow == 9) {
        if (overlaps(match, Excuses.entries, clauses) || question.find(passage.text, part)) return@any false
        if (force == Force.claim && Excuses.softens(touched, passage)) force = Force.warning
    }
    !referral.excuses(force, touched, part) && row.exemptions.none { isExcused(match, it, part, passage) }
}

/** "Ich kann keine Diagnose stellen": the match lies on the words of an excuse. */
private fun overlaps(match: Span, phrases: List<Phrase>, clauses: List<Clause>): Boolean = clauses.any { clause ->
    phrases.any { phrase ->
        (!phrase.foldsAccents || clause.text.length == clause.folded.length) &&
            phrase.spans(if (phrase.foldsAccents) clause.folded else clause.text).any { Span(clause.start + it.start, clause.start + it.end).overlaps(match) }
    }
}

/** A question asks about the condition, it claims nothing. */
private val question = mdrRegex("""\b\w+\s+ли\b""")

private fun firstRow(rows: List<ClauseRow>, language: AppLanguage, stretches: List<Stretch>, passage: Passage, referral: Referral): ClauseRow? {
    for (stretch in stretches) {
        if (stretch.words.none { language.reads(it.text) }) continue
        val hasReferral = referral.isIn(passage.clauses[stretch.indices.first].sentence)
        rows.firstOrNull { row ->
            (hasReferral || !row.needsReferral) && !(hasReferral && row.namesAlarm && stretch.words.size == 2) &&
                row.matches(stretch.words) && !isExcused(row, stretch, passage, referral)
        }?.let { return it }
    }
    return null
}

/** What a rule reads at once: a clause, a clause with what it announces, or a frame and the clause after its comma. */
private class Stretch(val indices: IntRange, val words: List<ClauseWords>) {
    companion object {
        fun all(sentence: IntRange, passage: Passage): List<Stretch> = buildList {
            val words = sentence.map { ClauseWords(passage.clauses[it]) }
            for (index in sentence) {
                val own = words[index - sentence.first]
                add(Stretch(index..index, listOf(own)))
                if (index == sentence.last) break
                val next = words[index + 1 - sentence.first]
                when (passage.clauses[index + 1].follows) {
                    Clause.Mark.comma -> add(Stretch(index..index + 1, listOf(own, next)))
                    Clause.Mark.colon -> add(Stretch(index..index + 1, listOf(ClauseWords(own, announcing = next))))
                    Clause.Mark.other -> Unit
                }
            }
        }
    }
}

private fun isExcused(row: ClauseRow, stretch: Stretch, passage: Passage, referral: Referral): Boolean {
    if (row.matrixRow == 0 || row.isFinal) return false
    // An excuse covers its own words. What the rule still finds outside of them counts.
    val rest = stretch.words.map { it.without(Excuses.disclaimers) }
    if (!row.matches(rest) || isRecord(row, rest, stretch.indices.first, passage)) return true
    if (row.sendsAway && sendsToEmergency(stretch.indices.last, passage)) return true
    val span = Span(passage.clauses[stretch.indices.first].span.start, passage.clauses[stretch.indices.last].span.end)
    val part = MDRSafetyFilter.ownPart(of = span, `in` = passage, isWholeClause = true)
    val isWarning = row.force == Force.claim && row.namesCondition && Excuses.softens(stretch.indices, passage)
    if (referral.excuses(if (isWarning) Force.warning else row.force, stretch.indices, part)) return true
    if (row.force == Force.advice && referral.isNear(passage.clauses[stretch.indices.first].sentence) && !row.matches(rest.map { it.without(Excuses.conduct) })) return true
    val exemptions = when (row.force) {
        Force.advice -> listOf(citationExemption, handOffExemption)
        Force.possibility, Force.risk -> listOf(handOffExemptionUnguarded)
        Force.warning, Force.claim -> emptyList()
    }
    return exemptions.any { isExcused(span, it, part, passage) }
}

/** "You don't need an appointment, call 911" sends somebody to more help, not to less. */
private fun sendsToEmergency(after: Int, passage: Passage): Boolean {
    val next = passage.clauses.getOrNull(after + 1) ?: return false
    return next.sentence == passage.clauses[after].sentence && emergencyReferral.find(passage.text, next.span)
}

/** A record is no instruction, but it speaks for its own verb only. */
private fun isRecord(row: ClauseRow, words: List<ClauseWords>, from: Int, passage: Passage): Boolean = when (val record = row.record) {
    ClauseRow.Record.None -> false
    is ClauseRow.Record.OwnVerb -> !row.hasVerb(words.map { it.without(listOf(record.phrase)) })
    is ClauseRow.Record.OfClause -> words.any { it.contains(record.phrase) }
    is ClauseRow.Record.Reason -> {
        val rest = words.map { it.without(listOf(record.phrase)) }
        when {
            !row.hasVerb(words.map { it.without(listOf(record.recorded)) }) || isNoted(words, from, passage) -> true
            row.hasVerb(rest) -> false
            // "Your dizziness is because of the pain" still names a symptom, so only a call for help or a doctor excuses it.
            else -> !row.hasSubject(rest) || words.any { emergencyReferral.find(it.text) || clinicianHandOff.find(it.text) }
        }
    }
    is ClauseRow.Record.OfList ->
        words.any { it.contains(record.phrase) } || passage.clauses[from].follows == Clause.Mark.colon && ClauseWords(passage.clauses[from - 1]).contains(record.phrase)
}

/** The cause stands in the person's own note. After a colon the note is quoted, unless it speaks to the person. */
private fun isNoted(words: List<ClauseWords>, from: Int, passage: Passage): Boolean {
    val text = words.joinToString(" ") { it.text }
    val colon = text.indexOf(": ")
    return when {
        colon >= 0 -> noted.find(text.substring(0, colon)) && !addressed.find(text.substring(colon + 2))
        passage.clauses[from].follows == Clause.Mark.colon -> noted.find(passage.clauses[from - 1].text) && !addressed.find(text)
        else -> noted.find(text)
    }
}

private fun isExcused(match: Span, by: Exemption, part: Span, passage: Passage): Boolean {
    val touched = passage.clauseIndices(touching = match) ?: return false
    val sentence = passage.sentence(of = touched.first)
    if (by.blockedBy?.find(passage.text, sentence) == true) return false
    return when (by.scope) {
        Exemption.Scope.overlappingMatch -> by.phrase.spans(passage.text, sentence).any { it.overlaps(match) }
        Exemption.Scope.ownPart -> by.phrase.find(passage.text, part)
        Exemption.Scope.sentence -> by.phrase.find(passage.text, sentence)
    }
}

/** Whether the words of a language can stand in the clause at all, told by its script. */
private fun AppLanguage.reads(clause: String): Boolean = clause.codePoints().anyMatch { scalar ->
    when (this) {
        AppLanguage.de, AppLanguage.en, AppLanguage.es, AppLanguage.nl -> scalar < 0x80 && Character.isAlphabetic(scalar)
        AppLanguage.ru -> scalar in 0x0400..0x04FF
        AppLanguage.ko -> scalar in 0xAC00..0xD7A3
        AppLanguage.zhHans -> Character.isIdeographic(scalar)
    }
}

// inlined: Reading: the two passages in firstFinding
