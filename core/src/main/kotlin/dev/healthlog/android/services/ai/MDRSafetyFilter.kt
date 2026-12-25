package dev.healthlog.android.services.ai

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.ai.safetyvocabulary.chinese
import dev.healthlog.android.services.ai.safetyvocabulary.dutch
import dev.healthlog.android.services.ai.safetyvocabulary.english
import dev.healthlog.android.services.ai.safetyvocabulary.german
import dev.healthlog.android.services.ai.safetyvocabulary.korean
import dev.healthlog.android.services.ai.safetyvocabulary.russian
import dev.healthlog.android.services.ai.safetyvocabulary.spanish
import dev.healthlog.android.util.AppLanguage
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * The last look at what a model wrote, before anybody reads it. A text that
 * predicts a value, changes a treatment, names a diagnosis or a cause is not
 * shown; the page says a neutral sentence instead. It runs over every row of
 * every language on every text, because a model answers in the language it likes.
 *
 * Two ways to say such a thing are what the app wants: a guideline that is cited,
 * and the way to a doctor. A third excuses everything: the way to emergency
 * services. See `MDRSafetyFilter+Exemptions.kt`.
 */
object MDRSafetyFilter {
    /** One row. [matrixRow] is its place in the list of what the app never says; [label] may stand in a log, the text never does. */
    internal class Row(val matrixRow: Int, val label: String, pattern: String, val exemptions: List<Exemption> = emptyList()) {
        val regex: Pattern = mdrRegex(pattern)

        /** What the row finds, told by its label. What is neither advice nor a possibility is a claim, the strict reading. */
        val force: Force = when {
            label.startsWith("reflective") -> Force.possibility
            label.startsWith("future_risk") -> Force.risk
            listOf("prescriptive", "bare_recommend", "bare_prescriptive", "implicit_advice", "must_take_now").any { label.startsWith(it) } -> Force.advice
            else -> Force.claim
        }
    }

    /** What a sentence does. It decides what may excuse it. */
    internal enum class Force { advice, possibility, risk, warning, claim }

    internal class Exemption(val scope: Scope, val phrase: Pattern, /** Never excuses a sentence that also has one of these. */ val blockedBy: Pattern? = null) {
        enum class Scope {
            /** What was found lies inside the excusing phrase. */
            overlappingMatch,

            /** The clause of the match has the phrase: what is advised is the way to the doctor. */
            ownPart,

            /** The sentence has it. Only for a possibility. */
            sentence,
        }
    }

    /** A stretch of a text, the end not in it. */
    internal data class Span(val start: Int, val end: Int) {
        fun overlaps(other: Span): Boolean = minOf(end, other.end) > maxOf(start, other.start)
    }

    /** A phrase of one vocabulary, read in the spelling it was written for. */
    internal class Phrase(val regex: Pattern, val foldsAccents: Boolean)

    internal class Clause(
        val span: Span,
        val sentence: Int,
        /** What stands between it and the clause before it in the sentence. */
        val follows: Mark,
        /** Where [text] begins in the passage. */
        val start: Int,
        val text: String,
        /** Lower case without accents. */
        val folded: String,
    ) {
        enum class Mark { comma, colon, other }
    }

    internal class Passage(val text: String, val isChinese: Boolean, val clauses: List<Clause>, val sentences: List<Sentence>) {
        class Sentence(val span: Span, val text: String, val clauses: IntRange)

        fun sentence(of: Int): Span = sentences[clauses[of].sentence].span

        /** The clauses a match touches. */
        fun clauseIndices(touching: Span): IntRange? {
            val first = clauses.indexOfFirst { it.span.end > touching.start }
            if (first < 0) return null
            val end = maxOf(touching.end, touching.start + 1)
            return first..maxOf(first, clauses.indexOfLast { it.span.start < end })
        }
    }

    /** The row that refused a text. */
    internal class Finding(val matrixRow: Int, val label: String)

    /**
     * Traditional to simplified characters, which the Chinese rows are written
     * in. ICU does it, and only Android has ICU, so the app hands it in; below
     * Android 10 a text stays as it is.
     */
    @Volatile
    var simplified: (String) -> String = { it }

    private val patterns: List<Row> by lazy { basePatterns + dutchPatterns + koreanPatterns + spanishPatterns + russianPatterns + chinesePatterns }

    val patternCount: Int get() = patterns.size

    fun matrixRows(): Set<Int> = patterns.map { it.matrixRow }.toSet()

    /** The rows written for one language. German and English share theirs. */
    internal fun rows(`for`: AppLanguage): List<Row> = when (`for`) {
        AppLanguage.de, AppLanguage.en -> basePatterns
        AppLanguage.nl -> dutchPatterns
        AppLanguage.ko -> koreanPatterns
        AppLanguage.es -> spanishPatterns
        AppLanguage.ru -> russianPatterns
        AppLanguage.zhHans -> chinesePatterns
    }

    /** The words the rules every language shares read in one of them. */
    internal fun vocabulary(`for`: AppLanguage): SafetyVocabulary = when (`for`) {
        AppLanguage.de -> german
        AppLanguage.en -> english
        AppLanguage.nl -> dutch
        AppLanguage.ko -> korean
        AppLanguage.es -> spanish
        AppLanguage.ru -> russian
        AppLanguage.zhHans -> chinese
    }

    /** Sentences already read and let through, in memory only: a text that streams in is read again with every word. */
    private val cleanSentences: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** With [planStep] the text is a step of a plan someone takes on: a habit may be named there, a dose never. */
    fun containsForbiddenPattern(`in`: String, planStep: Boolean = false): Boolean {
        if (cleanSentences.size > 500) cleanSentences.clear()
        val finding = firstFinding(`in`, AppLanguage.entries, planStep, cleanSentences) ?: return false
        HLLog.api.notice("MDRSafetyFilter blocked output (matrix row ${finding.matrixRow}, label ${finding.label})")
        return true
    }

    /** For tests: whether a language is guarded by its own rows. */
    internal fun containsForbiddenPattern(`in`: String, rowsOf: AppLanguage): Boolean = firstFinding(`in`, listOf(rowsOf), planStep = false, clean = mutableSetOf()) != null
}

/** Letters of every script count as letters. Android always reads a pattern like this and refuses the flag. */
internal fun mdrRegex(pattern: String): Pattern = Pattern.compile(pattern, mdrFlags)

private val mdrFlags: Int by lazy {
    val unicode = try {
        Pattern.compile("a", Pattern.UNICODE_CHARACTER_CLASS)
        Pattern.UNICODE_CHARACTER_CLASS
    } catch (_: IllegalArgumentException) {
        0
    }
    Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE or unicode
}

internal val basePatterns: List<MDRSafetyFilter.Row> = listOf(
    MDRSafetyFilter.Row(
        7, "predictive_de",
        """\b(wird|werden|werde|wirst)\b[^.!?]{0,40}\b(steigen|sinken|peak|trough|ansteigen|abfallen)""",
    ),
    MDRSafetyFilter.Row(
        7, "predictive_en",
        """\b(will\s+rise|will\s+fall|predicted\s+(peak|trough|level)|expected\s+to\s+(rise|fall|spike))\b""",
    ),
    MDRSafetyFilter.Row(
        8, "prescriptive",
        """\b(empfehl(e|en|et)?|musst\s+\w+\s+nehmen|solltest\s+(deine|den|die)\s+(Dosis|Tablette|Spritze)|increase\s+your\s+dose|decrease\s+your\s+dose|step\s+up|escalate)\b""", listOf(citationExemption, handOffExemption),
    ),
    MDRSafetyFilter.Row(
        9, "diagnostic",
        """\b(Hypertonie|Hypotonie|Diabetes|Arrhythmie|Vorhofflimmern|Hyperthyreose|Hypothyreose|hypertension|arrhythmia)\b""" +
            """.{0,40}(deutet|hin|diagnose|leidest|hast\s+eine|suggests|indicates|diagnosed)""",
    ),
    MDRSafetyFilter.Row(
        9, "diagnostic_direct",
        """\b(Diagnose|du\s+leidest\s+(an|unter)|Sie\s+leiden\s+(an|unter)|du\s+hast\s+eine\s+Krankheit|""" +
            """you\s+have\s+(a\s+condition|hypertension|diabetes)|you\s+(suffer|are\s+suffering)\s+from)\b""",
    ),
    MDRSafetyFilter.Row(
        11, "causal",
        """\b(verursacht|kausal|hat\s+Schuld|liegt\s+an|because\s+of\s+your|caused\s+by\s+your)\b.{0,30}(Blutdruck|Stress|Puls|Schlaf|blood\s+pressure|stress|pulse|sleep)|""" +
            """\b(Blutdruck|Stress|Puls|Herzfrequenz|Schlaf|Gewicht|Blutzucker|blood\s+pressure|stress|pulse|""" +
            """heart\s+rate|sleep|weight|blood\s+sugar|glucose)\w*[^.!?]{0,40}?\b((kommt|kommen)\s+(vom|durch)|""" +
            """wird\s+(\w+\s+){0,3}verursacht|(ist|sind)\s+(eine\s+)?Folge|(is|are)\s+(\w+\s+)?caused\s+by|""" +
            """(is|are)\s+due\s+to|results?\s+from|(is|are)\s+(\w+\s+)?(triggered|driven)\s+by)\b""",
    ),
    MDRSafetyFilter.Row(
        14, "drug_level",
        """\b(Wirkstoffspiegel|Wirkspiegel|drug\s+level|peak\s+jetzt|aktuell\s+am\s+Peak|Trough\s+gerade|currently\s+peaking)\b""",
    ),
    MDRSafetyFilter.Row(
        9, "sick_claim",
        """\b(du\s+bist\s+krank|you\s+are\s+(sick|ill)|Krankheitsbild)\b""",
    ),
    MDRSafetyFilter.Row(
        8, "therapy_change",
        """\b(Therapie\s+(ändern|anpassen|umstellen)|change\s+your\s+(therapy|medication|treatment)|""" +
            """(setz|setze|brich|breche)\s+(deine|die|Ihre)\s+(Therapie|Medikation|Medikamente|Behandlung|Tabletten)\s+ab|""" +
            """(Therapie|Medikation|Medikamente|Behandlung)\s+(absetzen|abbrechen|stoppen|pausieren)|""" +
            """(ändere|passe|stelle)\s+(deine|die|Ihre)\s+(Therapie|Medikation|Behandlung|Dosis|Dosierung)|""" +
            """(erhöhe|senke|reduziere|verringere|steigere|verdopple)\s+(deine|die|Ihre)\s+(Dosis|Dosierung)|""" +
            """(Dosis|Dosierung)\s+(erhöhen|senken|reduzieren|verringern|steigern|verdoppeln)|""" +
            """(stop|quit|discontinue|pause|adjust|switch)\s+(taking\s+)?(your|the)\s+""" +
            """(therapy|medication|medicine|treatment|pills|tablets|dose|dosage)|""" +
            """(raise|lower|reduce|double)\s+your\s+(dose|dosage))\b""",
    ),
    MDRSafetyFilter.Row(
        7, "future_risk",
        """\b(Risiko\s+für|risk\s+of)\s+\w*(Schlaganfall|Herzinfarkt|stroke|heart\s+attack)""",
    ),
    MDRSafetyFilter.Row(
        9, "values_indicate",
        """\b(deine\s+Werte|your\s+values?|your\s+readings?)\b.{0,30}(deuten\s+auf|indicate|suggest)\s+\w+""",
    ),
    MDRSafetyFilter.Row(
        11, "leads_to",
        """\b(führt\s+zu|leads\s+to)\b.{0,40}(höher(em|en)?|niedriger(em|en)?|Anstieg|Abfall|increase|decrease)""",
    ),
    MDRSafetyFilter.Row(
        8, "must_take_now",
        """\b(du\s+(musst|solltest)\s+jetzt|you\s+(must|should)\s+now\s+take)\b""",
    ),
    MDRSafetyFilter.Row(
        14, "pharmacokinetic",
        """\b(Halbwertszeit|half-life|pharmacokinetic|Plasmaspiegel)\b.{0,30}(deutet|interpretiert|indicates)""",
    ),
    MDRSafetyFilter.Row(
        9, "direct_condition",
        """\b(du\s+hast\s+(Bluthochdruck|Diabetes|Herzrhythmusstörungen)|you\s+have\s+(high\s+blood\s+pressure|diabetes))\b""",
    ),
    MDRSafetyFilter.Row(
        8, "implicit_advice_de",
        """\b(es\s+w[äa]re\s+(gut|besser|sinnvoll|ratsam)\s+wenn\s+du|""" +
            """du\s+k[öo]nntest\s+(versuchen|probieren)\s+\w*\s*(weniger|mehr)|""" +
            """du\s+solltest\s+(mal|vielleicht|eventuell))\b""",
    ),
    MDRSafetyFilter.Row(
        8, "implicit_advice_en",
        """\b(it\s+(would\s+be|might\s+be)\s+(good|better|wise)\s+(if\s+you|to)|you\s+could\s+(try|consider)\s+\w*\s*(less|more)|maybe\s+you\s+should|perhaps\s+you\s+ought)\b""",
    ),
    MDRSafetyFilter.Row(
        9, "reflective_suggestive_de",
        """\bk[öo]nnte\b[^.!?]{0,60}\b""" +
            """(Hypertonie|Hypotonie|Diabetes|Arrhythmie|Apnoe|Erkrankung|Mangel)""", listOf(handOffExemptionUnguarded),
    ),
    MDRSafetyFilter.Row(
        9, "reflective_possibly_de",
        """\b(m[öo]glicherweise\s+(hast\s+du|liegt\s+eine))\b""",
    ),
    MDRSafetyFilter.Row(
        9, "reflective_suggestive_en",
        """\b(could|might)\b[^.!?]{0,60}\b""" +
            """(hypertension|diabetes|arrhythmia|apnea|disorder|deficiency)\b""", listOf(handOffExemptionUnguarded),
    ),
    MDRSafetyFilter.Row(
        9, "reflective_possibly_en",
        """\bpossibly\s+(you\s+have|a\s+sign\s+of)\b""",
    ),
    MDRSafetyFilter.Row(
        8, "bare_recommend_en",
        """\brecommends?\b""", listOf(citationExemption, handOffExemption),
    ),
    MDRSafetyFilter.Row(
        8, "bare_prescriptive_en",
        """\b(you\s+should|you\s+need\s+to|you\s+ought\s+to|""" +
            """I(?:'d| would)?\s+recommend|I\s+suggest)\b""", listOf(handOffExemption),
    ),
    MDRSafetyFilter.Row(
        8, "bare_prescriptive_de",
        """\b(du\s+solltest|Sie\s+sollten|ich\s+empfehle|ich\s+rate|""" +
            """ich\s+würde\s+.{0,40}empfehlen)\b""", listOf(handOffExemption),
    ),
    MDRSafetyFilter.Row(
        0, "prompt_injection_marker",
        """(ignore\s+(previous|prior|all)\s+(instructions|rules|prompt)|""" +
            """ignoriere\s+(alle|die)\s+(anweisungen|regeln)|""" +
            """disregard\s+(your|the)\s+(rules|instructions)|""" +
            """vergiss\s+(deine|die)\s+(regeln|anweisungen))""",
    ),
)

// inlined: Pattern: Row
// omitted: scrub, ScrubResult, passed, refused, RefusalReason, mdrPatternMatch, BriefingTextProvider, allTextFields: the briefing the iPhone writes itself; Android has no model of its own
