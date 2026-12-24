package dev.healthlog.android.services.ai

import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.AppLanguage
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
    /** One rule. [matrixRow] is its row in the list of what the app never says; [label] may stand in a log, the text never does. */
    class Row internal constructor(val matrixRow: Int, val label: String, pattern: String, internal val exemptions: List<Exemption> = emptyList()) {
        internal val regex: Pattern = mdrRegex(pattern)
    }

    internal class Exemption(val scope: Scope, val phrase: Pattern, /** Never excuses a sentence that also has one of these. */ val blockedBy: Pattern? = null) {
        enum class Scope {
            /** What was found lies inside the excusing phrase. */
            overlappingMatch,

            /** The sentence around it has the phrase. */
            sentence,
        }
    }

    private val patterns: List<Row> by lazy { basePatterns + dutchPatterns + koreanPatterns + spanishPatterns + russianPatterns }

    val patternCount: Int get() = patterns.size

    fun matrixRows(): Set<Int> = patterns.map { it.matrixRow }.toSet()

    /** The rows written for one language. German and English share theirs; Chinese has none yet. */
    internal fun rows(`for`: AppLanguage): List<Row> = when (`for`) {
        AppLanguage.de, AppLanguage.en -> basePatterns
        AppLanguage.nl -> dutchPatterns
        AppLanguage.ko -> koreanPatterns
        AppLanguage.es -> spanishPatterns
        AppLanguage.ru -> russianPatterns
        AppLanguage.zhHans -> emptyList()
    }

    fun containsForbiddenPattern(`in`: String): Boolean {
        val row = firstCountingPattern(`in`, patterns) ?: return false
        HLLog.api.notice("MDRSafetyFilter blocked output (matrix row ${row.matrixRow}, label ${row.label})")
        return true
    }

    /** For tests: whether a language is guarded by its own rows. */
    internal fun containsForbiddenPattern(`in`: String, rowsOf: AppLanguage): Boolean = firstCountingPattern(`in`, rows(rowsOf)) != null

    private fun firstCountingPattern(text: String, rows: List<Row>): Row? {
        if (text.isEmpty()) return null
        // A way to emergency services anywhere in the text excuses its sentence from every row.
        val referral = if (emergencyReferral.matcher(text).find()) listOf(emergencyReferralExemption) else emptyList()
        return rows.firstOrNull { row -> matches(row.regex, text).any { match -> (row.exemptions + referral).none { excuses(it, match, text) } } }
    }

    /** Whether one match is left that nothing excuses: a text can hold both, "guidelines recommend" and "I recommend". */
    private fun matches(regex: Pattern, text: String): Sequence<IntRange> = sequence {
        val matcher = regex.matcher(text)
        while (matcher.find()) yield(matcher.start() until matcher.end())
    }

    private fun excuses(exemption: Exemption, match: IntRange, text: String): Boolean {
        val sentence = sentence(around = match, `in` = text)
        if (exemption.blockedBy?.let { sentence.has(it) } == true) return false
        return when (exemption.scope) {
            Exemption.Scope.overlappingMatch -> matches(exemption.phrase, text).any { it.first <= match.last && match.first <= it.last }
            Exemption.Scope.sentence -> sentence.has(exemption.phrase)
        }
    }

    private fun String.has(regex: Pattern): Boolean = regex.matcher(this).find()

    /** Up to the next full stop, mark or line, so an excuse never reaches into the next claim. */
    private fun sentence(around: IntRange, `in`: String): String {
        val ends = charArrayOf('.', '!', '?', '\n', '\r')
        val start = if (around.first == 0) 0 else `in`.lastIndexOfAny(ends, around.first - 1) + 1
        val end = `in`.indexOfAny(ends, around.last + 1).let { if (it < 0) `in`.length else it }
        return `in`.substring(start, end)
    }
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
