package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Exemption
import java.util.regex.Pattern

// What excuses a rule of [MDRSafetyFilter], and how far.

/** The concrete things that make a recommendation an instruction. No citation and no doctor excuses a sentence that names one. */
internal val concreteIntervention: Pattern = mdrRegex(
    """\b(Dosis|Dosierung|Tablette|Spritze|Therapie|Medikament\w*|""" + """dose|dosage|tablet|medication|therapy|treatment|""" +
    """dosering|tabletten|injectie\w*|spuit\w*|medicijn\w*|medicatie|behandeling\w*|pillen)\b|""" +
    """(용량|복용량|알약|정제|주사|치료|처방|약을|약은|약물|투약)|""" + """(반|한|두|세)\s*(알|정)|\d+\s*(mg|mcg|IU|단위|정|알)|""" +
    """\b(dosificaci[oó]n|pastillas?|comprimidos?|tabletas?|c[aá]psulas?|inyecci[oó]n\w*|""" +
    """medicaci[oó]n|medicamentos?|f[aá]rmacos?|tratamientos?|terapias?|insulina|pauta)\b|""" + """\d+\s*(ui|unidades)\b|""" +
    """\b(доз\w*|дозировк\w*|таблетк\w*|капсул\w*|инъекци\w*|укол\w*|препарат\w*|""" +
    """лекарств\w*|терапи\w*|лечени\w*|инсулин\w*)\b|\d+\s*(мг|мкг|ме|ед|единиц\w*)\b|""" +
    """剂量|药量|用量|药片|服药|服用|吃药|停药|换药|加药|减药|加量|减量|停用|加倍|减半|注射|胰岛素|治疗|疗法|""" + """[0-9一二两三半几]个?\s*(mg|mcg|μg|iu|毫克|微克|单位|片|粒|颗|针)""",
)

/** A recommendation whose subject is a guideline or the body behind it. */
internal val citedBodyRecommends: Pattern = mdrRegex(
    """\b(Leitlinien?|ESH|ESC|AHA|ACC|ADA|WHO|EMA|guidelines?)\s+""" + """(empfiehlt|empfehlen|recommends?|recommend)\b|""" +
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
    """\b(клиническ\w+\s+)?((?<!не )рекомендаци\w+|гайдлайн\w+|ESH|ESC|AHA|ACC|ADA|ВОЗ|WHO|EMA|Минздрав)\b""" +
    """[^.!?]{0,40}?\b(рекоменду\w+|совету\w+|рекомендован\w*)\b|""" +
    """(指南|共识|学会|协会|世界卫生组织|世卫组织|卫健委|ESH|ESC|AHA|ACC|ADA|WHO|EMA)[^。!?我]{0,30}?(建议|推荐)""",
)

/** A doctor by any ordinary name. */
private val germanClinician =
    """(\w*(ärztin|arzt|arztpraxis)|Praxis|Kardiolog\w+|Apotheke\w*)"""

private val englishClinician =
    """(your|a|the)\s+((family|own|local|primary\s+care)\s+)?""" +
    """(doctor|clinician|physician|pharmacist|GP|general\s+practitioner|cardiologist|clinic|surgery|practice)\b"""

/** The way to a doctor. */
internal val clinicianHandOff: Pattern = mdrRegex(
    """((ask|tell|see|consult|contact|call|ring|phone|visit)(ing)?\s+""" + englishClinician + """|""" +
    """(show|bring|take|give|mention)\b[^.!?]{0,30}\bto\s+""" + englishClinician + """|""" +
    """(discuss|check|speak|talk)(ing)?\s+((this|that|it|them)\s+)?(with|to)\s+""" + englishClinician + """|""" +
    """(deiner|deinem|ihrer|ihrem|deine|deinen|ihre|ihren|einer|einem|zum|zur|die|den|der|einen|eine)\s+""" + germanClinician +
    """\b[^.!?]{0,20}\b""" +
    """(zeig\w*|frag\w*|geben|sag\w*|vorleg\w*|gehen|sprech\w*|besprech\w*|klär\w*|(an|auf|be)?(zu)?(rufen|suchen)|kontaktier\w*)|""" +
    """\b(frag\w*|zeig\w*)\b[^.!?]{0,20}\b""" + germanClinician + """\b|""" + """\bTermin\s+(bei|in|mit)\s+\w+\s+""" + germanClinician +
    """\b|""" + """talk\s+to\s+your\s+(doctor|clinician)|""" + """discuss(ing)?\s+(this\s+)?with\s+your\s+(doctor|clinician)|""" +
    """mit\s+(deiner|Ihrer|deinem|Ihrem|einer|einem)\s+""" + germanClinician + """\b|""" +
    """ärztlich\s+(abklären|besprechen)|ärztliche[nr]?\s+(Hilfe|Rat)\b|""" +
    """\b(met|aan|door|bij)\s+(je|jouw|uw|een|de)\s+(huis)?(arts|dokter|behandelaar)\b|""" +
    """\bvraag\s+(het\s+)?(ook\s+)?(je|jouw|uw)\s+(huis)?(arts|dokter)\b|""" +
    """\b(je|jouw|uw|een|de)\s+(huis)?(arts|dokter)\s+(\w+\s+){0,2}(bellen|raadplegen|bezoeken)\b|""" +
    """\braadpleeg\s+(je|jouw|uw|een)\s+(huis)?(arts|dokter)\b|""" + """\bmedisch\s+(laten\s+)?(beoordelen|onderzoeken|nakijken)|""" +
    """(의사|주치의|담당\s*의|전문의|의료진|약사)(와|과|에게|께|한테|랑)[^.!?]{0,20}""" +
    """(상담|상의|이야기|물어|여쭤|확인|보여|알리|알려|전화|연락|예약)|진료\s*(때|시|에서)[^.!?]{0,20}(확인|상담|이야기|물어)|""" +
    """\b(con|a|para|por)\s+(tu|su|un|una|el|la)\s+(m[eé]dic[oa]|doctor(a)?|profesional\s+(sanitari[oa]|de\s+(la\s+)?salud)|""" +
    """especialista|cardi[oó]log[oa]|equipo\s+m[eé]dico)\b|""" + """\bal\s+(m[eé]dico|doctor|especialista|cardi[oó]logo)\b|""" +
    """\b(consulta|valoraci[oó]n|revisi[oó]n)\s+m[eé]dica\b|""" + """\b(tu|su)\s+pr[oó]xima\s+(consulta|cita)|""" +
    """\b(обсуд\w+|поговор\w+|спрос\w+|уточн\w+|покаж\w+|обрат\w+|проконсульт\w+)\b""" +
    """[^.!?]{0,30}?\b(врач\w*|доктор\w*|кардиолог\w*|терапевт\w*|эндокринолог\w*|""" +
    """специалист\w*|медицинск\w+\s+(осмотр|обследовани\w+))|""" +
    """\b(у|к)\s+(вашего|вашему|вашим|своего|своему|своим|лечащего|лечащему)\s+(врача|врачу|врачом)\b|""" +
    """\bна\s+приём\w*\s+(у|к)\s+врач\w*|""" + """(问|咨询|请教|告诉|联系|找|看|跟|和|与|给|向|让|由)[^。!?]{0,6}(医生|大夫|医师|药师|医护人员|医疗团队)|""" +
    """(下次|下一次)(就诊|复诊|看诊)|就诊时|就医)""",
)

/** The way to emergency services or to somebody who listens. */
internal val emergencyReferral: Pattern = mdrRegex(
    """\b(call|dial|ring|phone|text|bel|bellen|llama|llamar|marca|marcar|w[aä]hl\w*|ruf\w*|anruf\w*)\b""" +
    """[^.!?]{0,30}\b(911|112|999|000|119|110|988|113|0800\s*111\s*0\s*111|116\s*123)\b|""" +
    """\b(911|112|999|110|113|116\s*123)\s+(\w+\s+)?(anrufen|anzurufen|w[aä]hlen|zu\s+w[aä]hlen|rufen|bellen|te\s+bellen)\b|""" +
    """(119|112|109)\s*(에|으로|번|를)?\s*(으로\s*|을\s*)?(전화|신고|부르|불러)|""" +
    """\bemergency\s+(services|help|care|room|department|number|line)\b|\b(ambulance|paramedics|poison\s+control)\b|""" +
    """\b(crisis|suicide|suicide\s+prevention)\s+(line|hotline|helpline|lifeline|text\s+line)\b|\bfindahelpline\b|""" +
    """\b(Notruf\w*|Rettungsdienst\w*|Rettungswagen|Notaufnahme|Notarzt|Notdienst|TelefonSeelsorge|Telefonseelsorge|""" +
    """Krisendienst\w*|Krisentelefon\w*|Giftnotruf\w*)\b|""" +
    """\b(alarmnummer|spoedeisende\s+hulp|ambulance|huisartsenpost|zelfmoordpreventie|crisislijn|113\s+zelfmoordpreventie)\b|""" +
    """\b(emergencias|ambulancia|urgencias|l[ií]nea\s+(de\s+)?(crisis|prevenci[oó]n\s+del\s+suicidio|024))\b|""" +
    """\b(звон\w+|позвон\w+|набер\w+|наб[ие]р\w+)\b[^.!?]{0,20}\b(112|103|911)\b|\b(скор(ую|ой|ая)(\s+помощ\w+)?|""" +
    """при[её]мн\w+\s+(покой|отделени\w+)|неотложн\w+\s+помощ\w+|лини\w+\s+(психологическ\w+\s+)?помощи|телефон\w*\s+доверия)\b|""" +
    """(응급실|구급차|응급\s*번호|응급\s*의료|자살\s*예방|정신건강\s*위기|위기\s*상담)|""" +
    """((拨打|致电|呼叫)[^。!?]{0,8}|[拨打])(120|110|119|112|911|999|995|12356)(?![0-9/])|急救|急诊|救护车|""" + """(心理|危机|自杀|生命)[^。!?]{0,6}热线""",
)

/** What never rides along in such a sentence: a dose or a change of one. */
internal val emergencyAntiLaundering: Pattern = mdrRegex(
    """\b(\d+\s*(mg|mcg|µg|ml|units?|Einheiten|IE|eenheden|unidades)\b|dose|dosage|Dosis|Dosierung|dosering|""" +
    """dosificaci[oó]n|increase|decrease|double|erh[oö]h\w*|verdoppel\w*|reduzier\w*|verhoog\w*|verlaag\w*|""" +
    """verdubbel\w*|aument\w*|reduc\w*|duplic\w*)\b|(용량|증량|감량|두\s*배)|""" +
    """剂量|药量|用量|加量|减量|加倍|减半|停药|换药|[0-9一二两三半几]个?\s*(mg|mcg|μg|iu|毫克|微克|单位|片|粒|颗|针)""",
)

internal val citationExemption = Exemption(Exemption.Scope.overlappingMatch, citedBodyRecommends, blockedBy = concreteIntervention)
internal val handOffExemption = Exemption(Exemption.Scope.ownPart, clinicianHandOff, blockedBy = concreteIntervention)

/** For a possibility: "this could be X, ask your doctor" is what the app wants to say. */
internal val handOffExemptionUnguarded = Exemption(Exemption.Scope.sentence, clinicianHandOff)
// inlined: emergencyReferralExemption, phrase: MDRSafetyFilter+Referral.kt, since build 365
