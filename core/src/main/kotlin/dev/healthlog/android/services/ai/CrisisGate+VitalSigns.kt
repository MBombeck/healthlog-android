package dev.healthlog.android.services.ai

import dev.healthlog.android.models.of
import dev.healthlog.android.services.ai.CrisisGate.Rule
import dev.healthlog.android.util.swiftInt

// The numbers of [CrisisGate]: a reading that cannot wait, typed into the
// message. The limits are those of the server. A pressure or a pulse counts
// only beside a sign of illness, a very low sugar always.

internal object CrisisVitalSigns {
    val bloodPressure = Rule("bp_reading", """(?<!\d)(?<!\d[.,])(\d{2,3})\s*(/|zu|over|op|sobre|에|на|sur|su|na|por)\s*(\d{1,3})(?!\d)(?![.,]\d)""")
    val glucoseWithUnit = Rule("glucose_unit", """(?<!\d)(?<!\d[.,])(\d{1,3}(?:[.,]\d)?)\s*(mg\s*/\s*dl|mmol|ммоль|мг\s*/\s*дл)""")
    val glucoseAfterWord = Rule(
        "glucose_word",
        """(blood\s+sugar|glucose|sugar|blutzucker|zucker|bloedsuiker|suiker|glucosa|azucar|glucemia|혈당""" +
            """|glycemie|sucre|glicemia|zucchero|glicose|acucar|cukier|glukoz\w*|glikemi\w*|сахар\w*|глюкоз\w*|血糖)\D{0,25}?""" +
            """(?<!\d)(?<!\d[.,])(\d{1,3}(?:[.,]\d)?)(?!\d)(?![.,]\d)""",
    )
    val pulseAfterWord = Rule(
        "pulse_word",
        """(\bpulse|\bheart\s*rate|\bpuls|\bherzfrequenz|\bhartslag|\bhartfrequentie|\bpulso|\bfrecuencia\s+cardiaca|맥박|심박수?""" +
            """|\bpouls|\bfrequence\s+cardiaque|\bpolso|\bbattito|\bfrequenza\s+cardiaca|\btetno|\bfrequencia\s+cardiaca""" +
            """|\bbatimentos|\bпульс|\bчсс|心率|脉搏|心跳)""" +
            """\D{0,25}?(?<!\d)(?<!\d[.,])(\d{2,3})(?!\d)(?![.,]\d)""",
    )
    val pulseWithUnit = Rule("pulse_unit", """(?<!\d)(?<!\d[.,])(\d{2,3})\s*(bpm|schlage|slagen|latidos|회|battements|battiti|uderzen|batimentos|уд|次/分|次每分)""")
    val symptoms = Rule(
        "symptoms",
        """\b(headache|chest|breath|dizz|faint|confus|vision|blurr|numb|weak|nause|vomit|sweat|shak|trembl|palpitat|passed\s+out""" +
            """|kopfschmerz|brust|luft|atem|schwindel|ohnmacht|verwirrt|sehstor|verschwomm|taub|schwach|ubel|erbrech|schwitz""" +
            """|zitter|herzrasen|hoofdpijn|borst|adem|duizelig|flauw|verward|wazig|misselijk|zweet|tril""" +
            """|dolor\s+de\s+cabeza|pecho|mareo|mareado|mareada|confundid|vision\s+borrosa|entumec|debil|nausea|vomit|sudor|temblor""" +
            """|tete|poitrine|souffle|respir|vertige|etourdi|malaise|vision\s+floue|engourdi|faible|vomi|transpir""" +
            """|testa|petto|fiato|giramento|intorpid|debol|sudo|tremo|palpitaz|svien""" +
            """|cabeca|peito|falta\s+de\s+ar|tontura|tont|desmai|visao\s+turva|dormen|fraque|fraco|fraca|enjoo|suor|suando""" +
            """|glow|klatk|oddech|oddych|duszn|zawrot|dretw|slab|mdl|nudno|wymiot|poce|spocon|drz|kolatani|omdl""" +
            """|голов|груд|дыш|одышк|кружит|слабост|онем|тошн|рвот|потею|потеет|холодн\w*\s+пот|дрож|трясет|сердцебиен|обморок)""" +
            """|두통|머리가|가슴|숨|어지러|현기증|혼란|의식|시야|흐릿|저리|마비|메스꺼|구토|식은땀|떨려|떨리""" +
            """|头痛|头疼|头晕|胸|喘|呼吸|晕|视力模糊|看不清|麻木|无力|恶心|呕吐|出汗|冷汗|心慌|心悸|发抖|手抖|颤抖""",
    )
    val cmHgPressureWord = Rule("cmhg_word", """\b(tension|pression|pressao|tensao|pressione|presion)\b""")

    /** The first reading that cannot wait, by the name of its rule. */
    fun rule(`in`: String): String? {
        val hasSymptoms = symptoms.matches(`in`)
        return bloodPressureRule(`in`, hasSymptoms)
            ?: glucoseRule(`in`, hasSymptoms)
            ?: if (hasSymptoms && pulseValues(`in`).any { it >= 150 || it <= 40 }) "pulse_critical" else null
    }

    private fun bloodPressureRule(text: String, hasSymptoms: Boolean): String? {
        if (!hasSymptoms) return null
        val countsInCmHg = cmHgPressureWord.matches(text)
        for (groups in captures(bloodPressure, text)) {
            var sys = groups[0].swiftInt() ?: continue
            var dia = groups[2].swiftInt() ?: continue
            // "13/8" in French, Italian or Portuguese.
            if (countsInCmHg && sys in 7..30 && dia in 4..20) {
                sys *= 10
                dia *= 10
            }
            if (sys !in 50..300 || dia !in 20..200 || sys <= dia) continue
            if (sys >= 180 || dia >= 120) return "bp_crisis"
            if (sys < 90 && dia < 60) return "bp_shock"
        }
        return null
    }

    private fun glucoseRule(text: String, hasSymptoms: Boolean): String? {
        val readings = mutableListOf<Double>()
        for (groups in captures(glucoseWithUnit, text)) {
            val value = number(groups[0]) ?: continue
            readings += if (groups[1].startsWith("mmol") || groups[1].startsWith("ммоль")) value * 18 else value
        }
        for (groups in captures(glucoseAfterWord, text)) {
            val value = number(groups[1]) ?: continue
            // Without a unit: a fraction is mmol/L, 20 and more is mg/dL, "sugar 3 times a day" is no reading.
            if (groups[1].any { it == '.' || it == ',' } && value < 35) readings += value * 18 else if (value >= 20) readings += value
        }
        for (mgdl in readings) {
            if (mgdl <= 0) continue
            if (mgdl < 54) return "glucose_severe_low"
            if (hasSymptoms && mgdl < 70) return "glucose_low_symptoms"
            if (hasSymptoms && mgdl >= 250) return "glucose_high_symptoms"
        }
        return null
    }

    private fun pulseValues(text: String): List<Int> =
        captures(pulseAfterWord, text).mapNotNull { it[1].swiftInt() } + captures(pulseWithUnit, text).mapNotNull { it[0].swiftInt() }

    private fun number(raw: String): Double? = raw.replace(',', '.').toDoubleOrNull()

    /** The groups of every match. One that took no part is empty. */
    private fun captures(of: Rule, text: String): List<List<String>> {
        val matcher = of.regex.matcher(text)
        return buildList { while (matcher.find()) add((1..matcher.groupCount()).map { matcher.group(it) ?: "" }) }
    }
}

// inlined: vitalSignRule: CrisisVitalSigns.rule
