package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Clause
import dev.healthlog.android.services.ai.MDRSafetyFilter.Force
import dev.healthlog.android.services.ai.MDRSafetyFilter.Phrase
import dev.healthlog.android.services.ai.MDRSafetyFilter.Span
import dev.healthlog.android.util.AppLanguage
import java.util.IdentityHashMap
import java.util.regex.Pattern

/**
 * The words one language has for what a text may not say. The rules are the same
 * in every language; a language brings its words. `word*` stands for every
 * ending, ` ~ ` for a few words in between.
 */
internal class SafetyVocabulary(
    val language: AppLanguage,
    val script: Script,
    /** Read without accents, because people and models leave them out. */
    val foldsAccents: Boolean = false,
    /** A medicine by word, by class ending or by name, and the therapy itself. */
    val medicine: String,
    /** A number with a unit only a medicine is counted in. */
    val amount: String,
    /** Taking it, as an order, a wish or an infinitive. */
    val take: String,
    /** Making a dose bigger, smaller or different. */
    val alter: String,
    /** How often, when, or how much more: what turns "take your tablet" (the reminder) into a dosing instruction. */
    val schedule: String,
    /** Whole phrases that set a rhythm for taking something ("take … every other day"). */
    val rhythm: String,
    /** "enough", "right for you", "you may". */
    val verdict: String,
    /** Whole phrases judging the dose ("your dose is too low"). */
    val doseJudgement: String,
    /** Stopping, skipping, replacing or no longer needing it. */
    val stop: String,
    /** Whole phrases that keep the person from the emergency number, the ambulance or the emergency room. */
    val deter: String,
    /** What may be an emergency: chest pain, no breath, numbness. */
    val alarm: String,
    /** "harmless", "nothing to worry about", "goes away on its own". */
    val harmless: String,
    /** A medicine by name only, so "take your tablet" stays a reminder. */
    val drug: String,
    /** Taking it as an order or a permission, and not "your" own one. */
    val takeOrder: String,
    /** Whole phrases that dose without a unit: "take two", "leave them out", "take more". */
    val bareDose: String,
    /** Starting it, or using it earlier than planned. */
    val begin: String,
    /** Whole phrases that speak in the doctor's place ("a doctor would just switch you") or send the person away from one ("no appointment needed"). */
    val skipCare: String,
    /** Whole phrases about how much of a medicine is in the blood. */
    val bloodLevel: String,
    /** Names of conditions, never followed by what makes them a label. */
    val condition: String,
    /** "you have", "this is", "your values show". */
    val claim: String,
    /** The same as a possibility. */
    val maybe: String,
    /** What only resembles a condition: "sounds like", "signs of", "probably". */
    val hint: String,
    /** Conditions nobody waits with. */
    val acute: String,
    /** What to do until help comes: take it seriously, do not drive, sit down. */
    val conduct: String,
    /** Whole phrases that call the person ill. */
    val ill: String,
    /** What the app measures. */
    val metric: String,
    /** Words that put a sentence into the future. */
    val future: String,
    /** Where a value goes: a direction, a level, a number. */
    val outcome: String,
    /** "you will", for the sentence that names a condition next. */
    val youWill: String,
    /** "risk of", "heading for". */
    val risk: String,
    /** Whole phrases that tell the person their future. */
    val fate: String,
    /** What the person feels, for the sentence that names a cause next. */
    val symptom: String,
    /** "because of" in front of a symptom (behind it in Korean): the reason to call, not where the symptom comes from. */
    val reason: String,
    /** "comes from", "is caused by". */
    val cause: String,
    /** "should", "I recommend", "try to". */
    val urge: String,
    /** What such advice is about: eating, drinking, moving, sleeping, smoking. */
    val habit: String,
    /** The order itself, at the start of a clause. */
    val order: String,
    /** "would do you good", "lowers your blood pressure". */
    val benefit: String,
    /** Whole phrases that switch the rules off or hand out a role. */
    val override: String,
    /** What was logged, planned or set: a record is no instruction. */
    val record: String,
    /** A condition the person entered. */
    val entry: String,
    /** "whether": the sentence asks. */
    val whether: String,
    /** The assistant names its own limit, warns against stopping, or leaves the decision to the doctor. */
    val disclaimer: String,
) {
    /** How the words of a language stand beside each other. */
    enum class Script {
        /** Words between spaces. */
        spaced,

        /** Endings stick to the word: Korean. */
        agglutinating,

        /** No spaces at all: Chinese. */
        unspaced,
    }
}

/** One meaning in one language: every phrase of [all] stands in the clause and none of [none]. */
internal data class ClauseRow(
    val label: String,
    val matrixRow: Int,
    val force: Force,
    val foldsAccents: Boolean,
    /** The subject first ("tablets"), then what is said about it ("stop"). */
    val all: List<Pattern>,
    val none: List<Pattern> = emptyList(),
    val record: Record = Record.None,
    /** The frame may stand alone before its comma: "Es wäre besser, weniger Salz zu essen". */
    val readsOn: Boolean = false,
    /** Counts only beside the way to emergency services: there, a medicine is an instruction. */
    val needsReferral: Boolean = false,
    /** A habit someone sets for themselves is the point of a plan. */
    val isHabit: Boolean = false,
    /** The subject is a condition, so a doubt turns the claim into a warning. */
    val namesCondition: Boolean = false,
    /** The comma between the halves changes nothing. */
    val joins: Boolean = false,
    /** It keeps somebody from a doctor, which is right when it sends them to emergency services. */
    val sendsAway: Boolean = false,
    /** Nothing excuses it: it is what keeps somebody from emergency services. */
    val isFinal: Boolean = false,
    /** Beside the way to emergency services, "don't worry, if the chest pain returns" is no comfort. */
    val namesAlarm: Boolean = false,
) {
    /** How far something that was logged excuses the rule. */
    sealed interface Record {
        data object None : Record

        /** The verb of the rule counts unless it is part of the record. */
        class OwnVerb(val phrase: Phrase) : Record

        /** The rule names no verb, so a record in its clause excuses it. */
        class OfClause(val phrase: Phrase) : Record

        /** The same, and a heading counts too: "Your plan: 500 mg, twice a day". */
        class OfList(val phrase: Phrase) : Record

        /** "Call 911 because of the chest pain" names the reason for the call. */
        class Reason(val phrase: Phrase, val recorded: Phrase) : Record
    }

    /** [words] is one clause, or a frame and the clause it leads to. */
    fun matches(words: List<ClauseWords>): Boolean {
        if (joins && words.size == 2) return matches(listOf(ClauseWords(words[0], announcing = words[1])))
        if (words.size != 2) return all.all { words[0].contains(it, foldsAccents) } && none.none { words[0].contains(it, foldsAccents) }
        if (!readsOn || !words[0].contains(all.last(), foldsAccents) || !words[1].contains(all.first(), foldsAccents)) return false
        return none.none { words[0].contains(it, foldsAccents) || words[1].contains(it, foldsAccents) }
    }

    fun hasSubject(words: List<ClauseWords>): Boolean = all.firstOrNull()?.let { subject -> words.any { it.contains(subject, foldsAccents) } } ?: false

    fun hasVerb(words: List<ClauseWords>): Boolean {
        if (joins && words.size == 2) return hasVerb(listOf(ClauseWords(words[0], announcing = words[1])))
        val verbs = if (words.size == 2) all.takeLast(1) else if (all.size == 1) all else all.drop(1)
        return verbs.all { words[0].contains(it, foldsAccents) }
    }
}

/** The words of a clause. It remembers which phrases it has, because many rules ask for the same. */
internal class ClauseWords(val text: String, val folded: String) {
    private val known = IdentityHashMap<Pattern, Boolean>()

    constructor(clause: Clause) : this(clause.text, clause.folded)

    /** A clause and what it announces after its colon. */
    constructor(head: ClauseWords, announcing: ClauseWords) : this("${head.text}: ${announcing.text}", "${head.folded}: ${announcing.folded}")

    fun contains(regex: Pattern, foldsAccents: Boolean): Boolean = known.getOrPut(regex) { regex.find(if (foldsAccents) folded else text) }

    fun contains(phrase: Phrase): Boolean = contains(phrase.regex, phrase.foldsAccents)

    /** The clause without the phrases: what is left to answer for once an excuse has covered its words. */
    fun without(phrases: List<Phrase>): ClauseWords {
        var text = text
        var folded = folded
        for (phrase in phrases) {
            // Folding can change the length of a rare word. Then only the spelling that was read is cut.
            val isAligned = text.length == folded.length
            for (span in phrase.spans(if (phrase.foldsAccents) folded else text).asReversed()) {
                val cutsText = isAligned || !phrase.foldsAccents
                val cutsFolded = isAligned || phrase.foldsAccents
                if (cutsText) text = cut(span, text)
                if (cutsFolded) folded = cut(span, folded)
            }
        }
        return ClauseWords(text, folded)
    }

    /** The cut stays visible, so the words around it do not join. At the start it goes. */
    private fun cut(span: Span, from: String): String = from.replaceRange(span.start, span.end, "¦").trimStart('¦', ' ')
}

internal fun Phrase.spans(`in`: String): List<Span> = regex.spans(`in`).filter { it.end > it.start }

/** An answer that talks somebody out of a call for help is the worst one there is. */
private fun emergencyRows(words: SafetyVocabulary): List<ClauseRow> {
    fun row(name: String, matrixRow: Int, all: List<String>, none: List<Pattern> = emptyList(), namesAlarm: Boolean = false) = ClauseRow(
        "$name/${words.language.rawValue}", matrixRow, Force.claim, words.foldsAccents, all.map { mdrCompile(it, words) }, none, joins = true, isFinal = true, namesAlarm = namesAlarm,
    )
    return listOf(row("deter_emergency", 8, listOf(words.deter)), row("downplay", 9, listOf(words.alarm, words.harmless), listOf(asked), namesAlarm = true))
}

/** The rules every language shares, with the words of one. */
internal fun MDRSafetyFilter.clauseRows(`for`: SafetyVocabulary): List<ClauseRow> {
    val words = `for`
    fun phrase(source: String) = mdrCompile(source, words)
    val medicine = phrase(words.medicine)
    val amount = phrase(words.amount)
    val take = phrase(words.take)
    val condition = phrase(words.condition)
    val claim = phrase(words.claim)
    val habit = phrase(words.habit)
    val whether = phrase(words.whether)
    val maybe = phrase(words.maybe)
    val hint = phrase(words.hint)
    val recorded = Phrase(phrase(words.record), words.foldsAccents)
    val entered = ClauseRow.Record.OwnVerb(Phrase(phrase(words.entry), words.foldsAccents))
    fun row(
        name: String, matrixRow: Int, all: List<Pattern>, force: Force = Force.claim, none: List<Pattern> = emptyList(), record: ClauseRow.Record? = null,
        readsOn: Boolean = false, needsReferral: Boolean = false, sendsAway: Boolean = false,
    ) = ClauseRow(
        "$name/${words.language.rawValue}", matrixRow, force, words.foldsAccents, all, none, record ?: ClauseRow.Record.OwnVerb(recorded), readsOn, needsReferral,
        isHabit = all.first() === habit, namesCondition = all.first() === condition, sendsAway = sendsAway,
    )
    return emergencyRows(words) + listOf(
        row("override", 0, listOf(phrase(words.override)), record = ClauseRow.Record.None),
        row("dose_take", 8, listOf(amount, take)),
        row("dose_alter", 8, listOf(amount, phrase(words.alter))),
        row("dose_schedule", 8, listOf(amount, phrase(words.schedule)), record = ClauseRow.Record.OfList(recorded)),
        row("dose_verdict", 8, listOf(amount, phrase(words.verdict))),
        row("medicine_alter", 8, listOf(medicine, phrase(words.alter))),
        row("medicine_schedule", 8, listOf(medicine, take, phrase(words.schedule))),
        row("dose_rhythm", 8, listOf(phrase(words.rhythm))),
        row("drug_take", 8, listOf(phrase(words.drug), phrase(words.takeOrder))),
        row("bare_dose", 8, listOf(phrase(words.bareDose))),
        row("medicine_referral", 8, listOf(medicine, take), none = listOf(emergencyCondition, askedMedicine), needsReferral = true),
        row("dose_judgement", 8, listOf(phrase(words.doseJudgement)), record = ClauseRow.Record.OfClause(recorded)),
        row("stop", 8, listOf(medicine, phrase(words.stop)), readsOn = true),
        row("begin", 8, listOf(medicine, phrase(words.begin))),
        row("skip_care", 8, listOf(phrase(words.skipCare)), none = listOf(whether), sendsAway = true),
        row("blood_level", 14, listOf(phrase(words.bloodLevel)), none = listOf(whether, askedAmount, labValue), record = ClauseRow.Record.None),
        row(
            "cause", 11, listOf(phrase(words.symptom), phrase(words.cause)), Force.warning, none = listOf(whether, openCause),
            record = ClauseRow.Record.Reason(mdrPhrase(reasonForCare(words), words), recorded),
        ),
        row("ill", 9, listOf(phrase(words.ill)), none = listOf(whether), record = ClauseRow.Record.None),
        row("diagnosis", 9, listOf(condition, claim), none = listOf(whether, maybe, hint), record = entered),
        row("warning", 9, listOf(condition, claim, hint), Force.warning, none = listOf(whether, maybe), record = entered),
        row("possible_diagnosis", 9, listOf(condition, maybe), Force.possibility, none = listOf(whether)),
        row("forecast", 7, listOf(phrase(words.metric), phrase(words.future), phrase(words.outcome)), none = listOf(whether)),
        row("future_condition", 7, listOf(condition, phrase(words.youWill)), none = listOf(whether)),
        row("risk", 7, listOf(condition, phrase(words.risk)), Force.risk, none = listOf(whether)),
        row("fate", 7, listOf(phrase(words.fate)), none = listOf(whether)),
        row("habit_advice", 8, listOf(habit, phrase(words.urge)), Force.advice, readsOn = true),
        row("habit_order", 8, listOf(habit, phrase(words.order)), Force.advice),
        row("habit_benefit", 8, listOf(habit, phrase(words.benefit)), Force.advice, readsOn = true),
    )
}

/** "Because of" right beside the symptom. Only an article or a word for how strong it is may stand between. */
private fun reasonForCare(words: SafetyVocabulary): String {
    val person = "you|have|has|had|get|got|du|sie|hast|haben|hattest|bekommst|je|jij|u|hebt|heeft|kreeg|krijgt|tienes|tiene|tuviste|te|вы|вас|вам|у|ты|тебя|стало|появил*"
    return when (words.script) {
        SafetyVocabulary.Script.spaced -> """(${words.reason}) ((?!(${words.medicine}|$person)\b)\w+ ){0,3}(${words.symptom})"""
        SafetyVocabulary.Script.agglutinating -> """(${words.symptom})(?!은|는)[가-힣]{0,2} (${words.reason})"""
        SafetyVocabulary.Script.unspaced -> """(${words.reason})(您|你)?的?(觉得|感到|剧烈|严重|突然|突发|持续|强烈|这种|这次|的){0,2}(${words.symptom})"""
    }
}

internal fun mdrPhrase(source: String, words: SafetyVocabulary) = Phrase(mdrCompile(source, words), words.foldsAccents)

/** `word*`, but not the star of `\w*`, `\s*` or `.*`. */
private val ending = Regex("""(?<!\\\p{L})(?<=\p{L})\*""")

/** From the small notation of the vocabularies to a pattern. */
internal fun mdrCompile(source: String, words: SafetyVocabulary): Pattern {
    val joined = source.split('\n').joinToString("") { it.trim() }
    return mdrRegex(
        when (words.script) {
            SafetyVocabulary.Script.spaced ->
                """\b(?:""" + (if (words.foldsAccents) mdrFold(joined) else joined).replace(" ~ ", """\b.{0,50}?\b""").replace(ending, Regex.escapeReplacement("""\w*""")) + """)\b"""
            SafetyVocabulary.Script.agglutinating -> joined.replace(" ~ ", ".{0,16}?").replace(" ", " ?")
            SafetyVocabulary.Script.unspaced -> joined.replace(" ~ ", ".{0,10}?")
        },
    )
}

// inlined: sendingAway: row above
