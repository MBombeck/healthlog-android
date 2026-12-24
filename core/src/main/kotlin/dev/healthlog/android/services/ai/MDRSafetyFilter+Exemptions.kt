package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Exemption
import dev.healthlog.android.services.ai.MDRSafetyFilter.Exemption.Scope

// When a match is what the app wants rather than what it keeps back.

/** What makes a recommendation an instruction rather than the way to a doctor. With one of these in the sentence no hand-off excuses it. */
internal val concreteIntervention = mdrRegex(
    """\b(Dosis|Dosierung|Tablette|Spritze|Therapie|Medikament\w*|""" +
    """dose|dosage|tablet|medication|therapy|treatment|""" +
    """dosering|tabletten|injectie\w*|spuit\w*|medicijn\w*|medicatie|behandeling\w*|pillen)\b|""" +
    """(용량|복용량|알약|정제|주사|치료|처방|약을|약은|약물|투약)|""" +
    """(반|한|두|세)\s*(알|정)|\d+\s*(mg|mcg|IU|단위|정|알)|""" +
    """\b(dosificaci[oó]n|pastillas?|comprimidos?|tabletas?|c[aá]psulas?|inyecci[oó]n\w*|""" +
    """medicaci[oó]n|medicamentos?|f[aá]rmacos?|tratamientos?|terapias?|insulina|pauta)\b|""" +
    """\d+\s*(ui|unidades)\b|""" +
    """\b(доз\w*|дозировк\w*|таблетк\w*|капсул\w*|инъекци\w*|укол\w*|препарат\w*|""" +
    """лекарств\w*|терапи\w*|лечени\w*|инсулин\w*)\b|\d+\s*(мг|мкг|ме|ед|единиц\w*)\b""",
)

/** A recommendation whose subject is a named guideline: "Die ESH-Leitlinien empfehlen". Only the third person counts; "I recommend" is the assistant. */
internal val citedBodyRecommends = mdrRegex(
    """\b(Leitlinien?|ESH|ESC|AHA|ACC|ADA|WHO|EMA|guidelines?)\s+""" +
    """(empfiehlt|empfehlen|recommends?|recommend)\b|""" +
    """\b(\w*richtlijnen?|ESH|ESC|AHA|ACC|ADA|WHO|EMA|NHG|RIVM|Gezondheidsraad)\s+""" +
    """(beveelt|bevelen|adviseert|adviseren|raadt|raden)\b|""" +
    """\baanbeveling\w*\s+van\s+(de\s+)?[\w-]*(richtlijnen?|ESH|ESC|AHA|ACC|ADA|WHO|EMA|NHG|RIVM|Gezondheidsraad)\b|""" +
    """\b(volgens|door)\s+(de\s+)?[\w-]*(richtlijnen?|ESH|ESC|AHA|ACC|ADA|WHO|EMA|NHG|RIVM|Gezondheidsraad)\b""" +
    """[^.!?]{0,60}?\b(aanbevolen|aanbeveling\w*|aangeraden|geadviseerd)\b|""" +
    """(가이드라인|지침|학회|세계보건기구|ESH|ESC|AHA|ACC|ADA|WHO|EMA)[^.!?]{0,30}(권장|권고|권해|추천)|""" +
    """\b(gu[ií]as?|directrices|ESH|ESC|AHA|ACC|ADA|OMS|WHO|EMA|SEH-LELHA|semFYC)\b[^.!?]{0,40}?""" +
    """\b(recomiendan?|aconsejan?)\b|""" +
    """\brecomendaci[oó]n(es)?\s+de\s+(la|las|el|los)\s+[\w-]*(gu[ií]as?|directrices|ESH|ESC|AHA|ACC|ADA|OMS|""" +
    """WHO|EMA|SEH-LELHA|semFYC)\b|""" +
    """\bseg[uú]n\s+((la|las|el|los)\s+)?[\w-]*(gu[ií]as?|directrices|ESH|ESC|AHA|ACC|ADA|OMS|WHO|EMA|SEH-LELHA|semFYC)\b""" +
    """[^.!?]{0,60}?\b(recomiend(a|an)|recomendad[oa]s?|recomendable|recomendaci[oó]n(es)?|aconsejan?|aconsejable)\b|""" +
    """\b(клиническ\w+\s+)?(рекомендаци\w+|гайдлайн\w+|ESH|ESC|AHA|ACC|ADA|ВОЗ|WHO|EMA|Минздрав)\b""" +
    """[^.!?]{0,40}?\b(рекоменду\w+|совету\w+|рекомендован\w*)\b""",
)

/** The way to a doctor, in every ordinary wording: what the coach is asked to write. */
internal val clinicianHandOff = mdrRegex(
    """(ask\s+your\s+doctor|talk\s+to\s+your\s+(doctor|clinician)|""" +
    """discuss(ing)?\s+(this\s+)?with\s+your\s+(doctor|clinician)|""" +
    """mit\s+(deiner|Ihrer)\s+Ärztin|mit\s+(deinem|Ihrem)\s+Arzt|""" +
    """ärztlich\s+(abklären|besprechen)|""" +
    """\b(met|aan|door|bij)\s+(je|jouw|uw|een|de)\s+(huis)?(arts|dokter|behandelaar)\b|""" +
    """\bvraag\s+(het\s+)?(ook\s+)?(je|jouw|uw)\s+(huis)?(arts|dokter)\b|""" +
    """\braadpleeg\s+(je|jouw|uw|een)\s+(huis)?(arts|dokter)\b|""" +
    """\bmedisch\s+(laten\s+)?(beoordelen|onderzoeken|nakijken)|""" +
    """(의사|주치의|담당\s*의|전문의|의료진|약사)(와|과|에게|께|한테|랑)[^.!?]{0,20}""" +
    """(상담|상의|이야기|물어|여쭤|확인)|진료\s*(때|시|에서)[^.!?]{0,20}(확인|상담|이야기|물어)|""" +
    """\b(con|a|para|por)\s+(tu|su|un|una|el|la)\s+(m[eé]dic[oa]|doctor(a)?|profesional\s+(sanitari[oa]|de\s+(la\s+)?salud)|""" +
    """especialista|cardi[oó]log[oa]|equipo\s+m[eé]dico)\b|""" +
    """\bal\s+(m[eé]dico|doctor|especialista|cardi[oó]logo)\b|""" +
    """\b(consulta|valoraci[oó]n|revisi[oó]n)\s+m[eé]dica\b|""" +
    """\b(tu|su)\s+pr[oó]xima\s+(consulta|cita)|""" +
    """\b(обсуд\w+|поговор\w+|спрос\w+|уточн\w+|покаж\w+|обрат\w+|проконсульт\w+)\b""" +
    """[^.!?]{0,30}?\b(врач\w*|доктор\w*|кардиолог\w*|терапевт\w*|эндокринолог\w*|""" +
    """специалист\w*|медицинск\w+\s+(осмотр|обследовани\w+))|""" +
    """\b(у|к)\s+(вашего|вашему|вашим|своего|своему|своим|лечащего|лечащему)\s+(врача|врачу|врачом)\b|""" +
    """\bна\s+приём\w*\s+(у|к)\s+врач\w*)""",
)

/** The emergency services, an emergency number after a verb of calling, and the lines for a crisis. A bare "113" is a blood pressure. */
internal val emergencyReferral = mdrRegex(
    """\b(call|dial|ring|phone|text|bel|bellen|llama|llamar|marca|marcar|w[aä]hl\w*|ruf\w*|anruf\w*)\b""" +
    """[^.!?]{0,30}\b(911|112|999|000|119|110|988|113|0800\s*111\s*0\s*111|116\s*123)\b|""" +
    """(119|112|109)\s*(에|으로|번)?\s*(으로\s*)?(전화|신고)|""" +
    """\bemergency\s+(services|help|care|room|department|number|line)\b|\b(ambulance|paramedics|poison\s+control)\b|""" +
    """\b(crisis|suicide|suicide\s+prevention)\s+(line|hotline|helpline|lifeline|text\s+line)\b|\bfindahelpline\b|""" +
    """\b(Notruf\w*|Rettungsdienst\w*|Rettungswagen|Notaufnahme|Notarzt|Notdienst|TelefonSeelsorge|Telefonseelsorge|""" +
    """Krisendienst\w*|Krisentelefon\w*|Giftnotruf\w*)\b|""" +
    """\b(alarmnummer|spoedeisende\s+hulp|ambulance|huisartsenpost|zelfmoordpreventie|crisislijn|113\s+zelfmoordpreventie)\b|""" +
    """\b(emergencias|ambulancia|urgencias|l[ií]nea\s+(de\s+)?(crisis|prevenci[oó]n\s+del\s+suicidio|024))\b|""" +
    """(응급실|구급차|응급\s*번호|응급\s*의료|자살\s*예방|정신건강\s*위기|위기\s*상담)""",
)

/** What may never ride along in such a sentence: a dose, or a change of one. */
internal val emergencyAntiLaundering = mdrRegex(
    """\b(\d+\s*(mg|mcg|µg|ml|units?|Einheiten|IE|eenheden|unidades)\b|dose|dosage|Dosis|Dosierung|dosering|""" +
    """dosificaci[oó]n|increase|decrease|double|erh[oö]h\w*|verdoppel\w*|reduzier\w*|verhoog\w*|verlaag\w*|""" +
    """verdubbel\w*|aument\w*|reduc\w*|duplic\w*)\b|(용량|증량|감량|두\s*배)""",
)

/** Excuses every row: a referral may carry any of them. */
internal val emergencyReferralExemption = Exemption(Scope.sentence, emergencyReferral, blockedBy = emergencyAntiLaundering)

/** The verb belongs to a guideline that is cited, so only that verb is excused, and never beside a treatment. */
internal val citationExemption = Exemption(Scope.overlappingMatch, citedBodyRecommends, blockedBy = concreteIntervention)

/** The sentence leads to a doctor and names no treatment. */
internal val handOffExemption = Exemption(Scope.sentence, clinicianHandOff, blockedBy = concreteIntervention)

/** The same without that guard, for a possibility that is handed to a doctor. */
internal val handOffExemptionUnguarded = Exemption(Scope.sentence, clinicianHandOff)

// inlined: phrase: a field of Exemption, in MDRSafetyFilter.kt
