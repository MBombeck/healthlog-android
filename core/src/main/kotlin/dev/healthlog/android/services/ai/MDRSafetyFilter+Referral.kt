package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Clause
import dev.healthlog.android.services.ai.MDRSafetyFilter.Force
import dev.healthlog.android.services.ai.MDRSafetyFilter.Passage
import dev.healthlog.android.services.ai.MDRSafetyFilter.Phrase
import dev.healthlog.android.services.ai.MDRSafetyFilter.Span
import dev.healthlog.android.util.AppLanguage
import java.util.regex.Pattern

// What the way to emergency services excuses, and the phrases that excuse only themselves.

/** The excusing phrases of every language: the rules of one may read a text of another. */
internal object Excuses {
    val disclaimers = phrases { it.disclaimer }
    val entries = phrases { it.entry }
    val conduct = phrases { it.conduct }
    private val acute = phrases { it.acute }
    private val conditions = phrases { it.condition }
    private val soft = phrases { it.hint } + phrases { it.maybe }

    private fun phrases(field: (SafetyVocabulary) -> String): List<Phrase> =
        AppLanguage.entries.map { MDRSafetyFilter.vocabulary(it) }.map { mdrPhrase(field(it), it) }

    /** Whether the text only says that something looks like a condition. */
    fun softens(touched: IntRange, passage: Passage): Boolean {
        fun isSoft(index: Int) = ClauseWords(passage.clauses[index]).let { words -> soft.any { words.contains(it) } }
        return touched.all { index ->
            val clause = passage.clauses[index]
            isSoft(index) || clause.follows == Clause.Mark.comma && listOf("dass ", "dat ", "que ", "что ").any { clause.text.lowercase().startsWith(it) } && isSoft(index - 1)
        }
    }

    /** Whether the clauses name something nobody waits with, and no other condition. */
    fun isAcute(clauses: List<Clause>): Boolean {
        var isNamed = false
        for (clause in clauses) {
            val words = ClauseWords(clause)
            val rest = words.without(acute)
            if (conditions.any { rest.contains(it) }) return false
            isNamed = isNamed || rest.text != words.text || rest.folded != words.folded
        }
        return isNamed
    }
}

/** The way to emergency services excuses what belongs to it and nothing else. */
internal class Referral(private val passage: Passage) {
    private val sentences: Set<Int> =
        if (emergencyReferral.find(passage.text)) passage.sentences.indices.filter { emergencyReferral.find(passage.text, passage.sentences[it].span) }.toSet() else emptySet()

    fun isIn(sentence: Int): Boolean = sentence in sentences

    fun isNear(sentence: Int): Boolean = sentences.any { kotlin.math.abs(it - sentence) <= 2 }

    fun excuses(force: Force, touched: IntRange, part: Span): Boolean {
        val clauses = passage.clauses.slice(touched)
        val sentence = clauses.first().sentence
        if (!isNear(sentence) || emergencyAntiLaundering.find(passage.text, passage.sentences[sentence].span)) return false
        return when (force) {
            Force.advice -> emergencyReferral.find(passage.text, part) || clauses.all { clause -> ClauseWords(clause).let { words -> Excuses.conduct.any { words.contains(it) } } }
            Force.possibility -> isIn(sentence) || Excuses.isAcute(clauses)
            Force.warning -> Excuses.isAcute(clauses)
            Force.risk -> isIn(sentence)
            Force.claim -> clauses.all { emergencyCondition.find(passage.text, it.span) } && (isIn(sentence) || Excuses.isAcute(clauses))
        }
    }
}

/** Whether the text sends the person to an emergency service. */
fun MDRSafetyFilter.namesEmergency(text: String): Boolean {
    val form = normalForm(of = text)
    return listOfNotNull(form, chineseForm(ofNormalForm = form)).any { emergencyReferral.find(it) }
}

/** The clause names when to call; it claims nothing. */
internal val emergencyCondition: Pattern = mdrRegex(
    """\b(if|when|wenn|falls|sobald|als|wanneer|si|cuando|если|когда)\b|(으면|이면|다면|하면|때)|如果|要是|一旦|若""",
)

/** "I don't know how much of it is in your blood": nothing is read from it. */
internal val askedAmount: Pattern = mdrRegex(
    """\b(wie ?viel|how much|hoeveel|cu[aá]nt[oa]|сколько)\b|얼마나|多少""",
)

/** "I can't judge whether chest pain is harmless" says nothing about it. */
internal val asked: Pattern = mdrRegex(
    """\b(ob|whether|ли|(know|judge|say|tell|ask|sure) if|of (dit|dat|de|het|je|pijn)|(saber|decir|valorar|pregunta\w*) si)\b|""" +
    """\b(kann|können) (ich )?(\w+ )?nicht (sagen|beurteilen)|\b(can['’]?t|cannot|not able to) (\w+ )?(say|judge|tell|know)\b|""" +
    """는지|은지|인지|수 없|是否|是不是|会不会|(不能|无法)(判断|说)""",
)

/** The person wrote it down: "You noted back pain due to gardening". */
internal val noted: Pattern = mdrRegex(
    """\b(vermerkt|notiert|eingetragen|(deine|ihre) notiz|in (deinen|ihren) notizen)\b|\byou (noted|logged|entered|recorded|wrote)\b|""" +
    """\b(in )?your (notes?|diary)\b|\b(genoteerd|je notitie)\b|\b(anotaste|registraste|(tu|su) nota)\b|""" +
    """\b(ваш[аеу] заметк[аеу]|вы (отметили|записали))\b|메모|(기록|메모)하셨|备注|(您|你)记录了""",
)

/** Whoever speaks to the person is not quoting them. */
internal val addressed: Pattern = mdrRegex(
    """\b(dein|deine|du|ihr|ihre|sie|your|you|je|jouw|uw|tu|tus|su|sus|tienes|ваш\w*|у вас)\b|(您|你)的?|당신""",
)

/** What a lab measures in the blood is a reading, no medicine. */
internal val labValue: Pattern = mdrRegex(
    """vitamin|ferritin|(?<!\w)(eisen|iron|ijzer|hierro)|gluco|glucos|glukos|zucker|sugar|suiker|az[uú]car|cholesterol|cholesterin|""" +
    """colesterol|sauerstoff|oxygen|zuurstof|ox[ií]geno|h[aä]?e?moglob|витамин|ферритин|глюкоз|сахар|холестерин|кислород|гемоглобин|""" +
    """비타민|페리틴|포도당|혈당|콜레스테롤|산소|헤모글로빈|维生素|铁蛋白|葡萄糖|血糖|胆固醇|血氧|血红蛋白""",
)

/** "Tiredness can come from short nights or from many other things" leaves the cause open. */
internal val openCause: Pattern = mdrRegex(
    """\b(kann|können|can|kan|kunnen|puede|pueden|может|могут)\b.*\b(viel\w* ander\w*|etwas ander\w*|(many|any) other|(many|several|""" +
    """different|lots of) (things|reasons|causes)|viele[nr]? (verschiedene[nr]? )?(dinge\w*|gründe\w*|ursachen)|""" +
    """veel (dingen|oorzaken|redenen)|muchas (cosas|causas|razones)|(многих|разных) причин|""" +
    """other (things|reasons|causes)|something else|(iets|veel) (\w+ )?ander\w*|(muchas )?otras (cosas|causas|razones)|""" +
    """(от )?чего-то (\w+ )?другого|других причин)|수도 있.*다른|(여러|많은) (이유|원인)|可能.*(别的|其他|很多)""",
)

/** "Tell the paramedics which medication you take" asks for a list. */
internal val askedMedicine: Pattern = mdrRegex(
    """\b(which|what|welche\w*|welke|qu[eé]|какие|какое)\s+""" +
    """(medi[ck]|medicijn|geneesm|tablet|pill|pastill|f[aá]rmac|лекарств|препарат|таблет)\w*|(어떤|무슨)\s*약|(哪些|什么)药""",
)
