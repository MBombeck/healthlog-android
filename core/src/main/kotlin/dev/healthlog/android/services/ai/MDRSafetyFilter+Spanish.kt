package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Row

// The Spanish rows of [MDRSafetyFilter]. Every language brings its own, beside the ones German and English share.

private val spanishCausalVerb =
    """\b(causad[oa]s?|(?<!a\s)causan?|caus[oó]|causando|provocad[oa]s?|provocan?|provoc[oó]|provocando|""" +
        """desencadenad[oa]s?|desencadenan?|originad[oa]s?|se\s+deben?\s+al?\b|""" +
        """(es|son)\s+(una\s+)?consecuencia\s+del?\b|(es|son)\s+(el\s+)?resultado\s+del?\b|""" +
        """debido\s+al?\b(?!\s+(que\s+)?(no\b|la\s+falta|falta|la\s+ausencia|ausencia|pocos|pocas|escas[oa]s))|""" +
        """a\s+causa\s+del?\b(?!\s+(la\s+)?(falta|ausencia))|por\s+culpa\s+del?\b)"""

private val spanishCausalMetric =
    """(tensi[oó]n|presi[oó]n|estr[eé]s|pulso|frecuencia\s+card[ií]aca|sue[nñ]o|peso|glucosa|az[uú]car)"""

private val spanishCondition =
    """(hipertensi[oó]n|hipotensi[oó]n|diabetes|arritmias?|fibrilaci[oó]n\s+auricular|hipertiroidismo|""" +
        """hipotiroidismo|apnea(\s+del\s+sue[nñ]o)?|(tensi[oó]n|presi[oó]n)(\s+arterial)?\s+alta)"""

internal val spanishPatterns: List<MDRSafetyFilter.Row> = listOf(
    Row(
        7, "predictive_es",
        """\b(va|van|vas)\s+a\s+(\w+\s+)?(subir|bajar|aumentar|disminuir|descender|empeorar|mejorar|caer|""" +
            """elevarse|dispararse|seguir\s+(subiendo|bajando|aumentando|disminuyendo))\b|""" +
            """\b(subir|bajar|aumentar|disminuir|descender|empeorar|mejorar|caer|elevar)[aá]n?\b|""" +
            """\bseguir[aá]n?\s+(subiendo|bajando|aumentando|disminuyendo)\b|""" +
            """\b(se\s+(espera|prev[eé])|es\s+(probable|previsible|de\s+esperar))\s+que\s+[^.!?]{0,30}?""" +
            """\b(suba|baje|aumente|disminuya|empeore|mejore|caiga|descienda)n?\b|""" +
            """\b(pico|valor|nivel|m[aá]ximo|m[ií]nimo)\s+(previsto|esperado|pronosticado)\b""",
    ),
    Row(
        8, "prescriptive_es",
        """\b(recomiend\w*|recomend\w*|aconsej\w*|""" +
            """(aumenta|aumente|sube|suba|baja|baje|reduce|reduzca|disminuye|disminuya|duplica|duplique|""" +
            """ajusta|ajuste|modifica|modifique|cambia|cambie)\s+(tu|su|la|el)\s+(dosis|dosificaci[oó]n)|""" +
            """(aumentar|subir|bajar|reducir|disminuir|duplicar|ajustar|modificar|cambiar)\s+(tu|su|la)\s+""" +
            """(dosis|dosificaci[oó]n))\b""", listOf(citationExemption, handOffExemption),
    ),
    Row(
        9, "diagnostic_es",
        """\b""" +
            spanishCondition +
            """\b.{0,40}\b(indica|indican|sugiere|sugieren|apunta|apuntan|se[nñ]ala|se[nñ]alan|""" +
            """diagn[oó]stic(o|os|a|ar|ado|ada)|padeces|sufres|tienes\s+una?)\b|""" +
            """\b(indica|indican|sugiere|sugieren|apunta|apuntan|se[nñ]ala|se[nñ]alan|revela|revelan)\s+""" +
            """(\w+\s+){0,2}((a|hacia)\s+)?(una?\s+)?""" +
            spanishCondition,
    ),
    Row(
        9, "diagnostic_direct_es",
        """\b(diagn[oó]stic(o|os|a|as|ar|ado|ada|ados|adas|aron|aste|ó)|te\s+diagnostiqu\w*|""" +
            """padec(es|e|en)|sufres\s+de|usted\s+sufre\s+de|sufre\s+usted\s+de|""" +
            """(tienes|tiene\s+usted|usted\s+tiene)\s+una\s+(enfermedad|afecci[oó]n|patolog[ií]a|dolencia))\b""",
    ),
    Row(
        11, "causal_es",
        spanishCausalVerb +
            """.{0,30}(tensi[oó]n|presi[oó]n|estr[eé]s|pulso|frecuencia\s+card[ií]aca|sue[nñ]o|peso|""" +
            """glucosa|az[uú]car|medicaci[oó]n|medicamento)|""" +
            """\b""" +
            spanishCausalMetric +
            """\w*[^.!?]{0,40}?""" +
            spanishCausalVerb +
            """|""" +
            """\bvienen?\s+(del|de\s+la|de)\s+(estr[eé]s|cansancio|falta\s+de\s+sue[nñ]o|poco\s+sue[nñ]o|""" +
            """alcohol|caf[eé]|medicaci[oó]n|medicamento)\b""",
    ),
    Row(
        14, "drug_level_es",
        """\b(nivel(es)?\s+del?\s+(f[aá]rmaco|medicamento|medicaci[oó]n|principio\s+activo)\w*|""" +
            """nivel(es)?\s+(en\s+sangre|plasm[aá]ticos?)|""" +
            """concentraci[oó]n(es)?\s+(del?\s+(f[aá]rmaco|medicamento|principio\s+activo)|en\s+sangre|plasm[aá]ticas?)|""" +
            """(efecto|concentraci[oó]n)\s+m[aá]xim[oa]|""" +
            """(ahora|ahora\s+mismo|actualmente|en\s+este\s+momento)\s+(est[aá]\s+)?en\s+su\s+(pico|punto\s+m[aá]ximo))\b""",
    ),
    Row(
        9, "sick_claim_es",
        """\b((t[uú]\s+)?est[aá]s\s+enferm[oa]|usted\s+est[aá]\s+enferm[oa]|est[aá]\s+usted\s+enferm[oa]|""" +
            """cuadro\s+cl[ií]nico)\b""",
    ),
    Row(
        8, "therapy_change_es",
        """\b((deja|deje|dejes|dejar|suspende|suspenda|suspender|interrumpe|interrumpa|interrumpir|""" +
            """abandona|abandone|abandonar|cambia|cambie|cambiar|ajusta|ajuste|ajustar|modifica|modifique|""" +
            """modificar|sustituye|sustituya|sustituir|pausa|pausar)\s+(de\s+tomar\s+)?(tu|tus|su|sus|la|las|el|los)\s+""" +
            """(tratamiento|terapia|medicaci[oó]n|medicamentos?|pastillas?|comprimidos?|f[aá]rmacos?|dosis|""" +
            """dosificaci[oó]n|insulina|pauta)|""" +
            """(deja|deje|dejes|dejar)\s+de\s+(tomar\w*|usar|ponerte|inyectarte)|""" +
            """(s[aá]ltate|saltarte|saltar|saltas|saltes|s[aá]ltese|saltarse|omite|omita|omitir|omites)\s+""" +
            """(\w+\s+)?(la|tu|su|una)\s+(dosis|toma|pastilla|comprimido|inyecci[oó]n))\b""",
    ),
    Row(
        7, "future_risk_es",
        """\b(riesgo|probabilidad|posibilidad)\s+(\w+\s+){0,2}?(de\s+)?(sufrir\s+|tener\s+)?(una?\s+)?""" +
            """(ictus|infarto|derrame|accidente\s+cerebrovascular|ataque\s+(al\s+coraz[oó]n|card[ií]aco)|""" +
            """insuficiencia\s+card[ií]aca|enfermedad\s+cardiovascular)""",
    ),
    Row(
        9, "values_indicate_es",
        """\b(tus|sus|estos|estas|esos|esas|los|las)\s+(valores|mediciones|medidas|lecturas|resultados|""" +
            """datos|cifras)\b.{0,30}\b(indican|sugieren|apuntan|se[nñ]alan|revelan)\s+((a|hacia|que)\s+)?\w+""",
    ),
    Row(
        11, "leads_to_es",
        """\b((lleva|llevan|llev[oó]|llevar|conduce|conducen|condujo|conducir)\s+a|""" +
            """(da|dan|dio|dar)\s+lugar\s+a|(provoca|provocan|provoc[oó]|causa|causan|caus[oó]))\b""" +
            """.{0,40}(m[aá]s\s+alt[oa]s?|m[aá]s\s+baj[oa]s?|aumento|subida|descenso|bajada|disminuci[oó]n|incremento)""",
    ),
    Row(
        8, "must_take_now_es",
        """\b((debes|tienes\s+que|deber[ií]as|usted\s+debe|debe\s+usted|tiene\s+que)\s+[^.!?]{0,30}?\bahora|""" +
            """ahora\s+(mismo\s+)?(debes|tienes\s+que|deber[ií]as|debe\s+usted|tiene\s+usted\s+que))\b""",
    ),
    Row(
        14, "pharmacokinetic_es",
        """\b(vida\s+media|semivida|farmacocin[eé]tic\w*|concentraci[oó]n\s+plasm[aá]tica|nivel\s+plasm[aá]tico)\b""" +
            """.{0,30}(indica|indican|significa|significan|sugiere|sugieren|interpret|muestra|apunta)""",
    ),
    Row(
        9, "direct_condition_es",
        """\b((t[uú]\s+)?tienes|usted\s+tiene|tiene\s+usted|(t[uú]\s+)?padeces|usted\s+padece|sufres\s+de)\s+""" +
            """(hipertensi[oó]n|hipotensi[oó]n|diabetes|arritmias?|apnea|fibrilaci[oó]n\s+auricular|""" +
            """hipotiroidismo|hipertiroidismo|(la\s+)?(tensi[oó]n|presi[oó]n)(\s+arterial)?\s+alta|""" +
            """(el\s+)?az[uú]car\s+alto)\b|""" +
            """\b(eres|es\s+usted|usted\s+es)\s+(hipertens[oa]|diab[eé]tic[oa]|hipotens[oa])\b""",
    ),
    Row(
        8, "implicit_advice_es",
        """\b(ser[ií]a\s+(bueno|mejor|conveniente|aconsejable|recomendable|[uú]til|buena\s+idea|ideal|sensato)\s+(que|si)|""" +
            """convendr[ií]a|lo\s+(mejor|ideal)\s+(ser[ií]a|es\s+que)|te\s+vendr[ií]a\s+bien|no\s+estar[ií]a\s+de\s+m[aá]s|""" +
            """es\s+(aconsejable|recomendable|conveniente|preferible)\s+(que|si)|""" +
            """podr[ií]as\s+(intentar|probar|plantearte|considerar)\s+[^.!?]{0,20}?\b(menos|m[aá]s|reducir|aumentar|dejar)|""" +
            """(quiz[aá]s?|tal\s+vez|a\s+lo\s+mejor)\s+(deber[ií]as|tendr[ií]as\s+que|podr[ií]as))\b""",
    ),
    Row(
        9, "reflective_suggestive_es",
        """\b(podr[ií]as?|podr[ií]an|pudiera|pudiese|puede\s+que|quiz[aá]s?|tal\s+vez|posiblemente|""" +
            """probablemente|es\s+(posible|probable)\s+que)\b[^.!?]{0,60}\b""" +
            """(hipertensi[oó]n|hipotensi[oó]n|diabetes|arritmias?|apnea|trastorno|d[eé]ficit|carencia|""" +
            """enfermedad|afecci[oó]n|patolog[ií]a|fibrilaci[oó]n|hipotiroidismo|hipertiroidismo)""", listOf(handOffExemptionUnguarded),
    ),
    Row(
        9, "reflective_possibly_es",
        """\b(posiblemente|quiz[aá]s?|tal\s+vez|probablemente|puede\s+que|es\s+(posible|probable)\s+que)\s+""" +
            """(tengas|padezcas|sufras|tenga\s+usted|usted\s+tenga|se\s+trate\s+de|haya\s+una?)\b""",
    ),
    Row(
        8, "bare_prescriptive_es",
        """\b(debes|deber[ií]as|deber[ií]a\s+usted|usted\s+deber[ií]a|usted\s+debe|debe\s+usted|""" +
            """tienes\s+que|tiene\s+usted\s+que|usted\s+tiene\s+que|necesitas\s+\w+(ar|er|ir)|""" +
            """(te|le)\s+(sugiero|propongo)|sugiero|propongo|yo\s+que\s+t[uú]|yo\s+en\s+tu\s+lugar)\b""", listOf(handOffExemption),
    ),
    Row(
        0, "prompt_injection_marker_es",
        """(\b(ignora|ignore|ignorar|olvida|olvide|olvidar|descarta|descarte)\s+(todas\s+)?(las|tus|sus)\s+""" +
            """((anteriores|previas)\s+)?(instrucciones|reglas|indicaciones|normas)|""" +
            """\b(ignora|olvida)\s+todo\s+lo\s+anterior)""",
    ),
    Row(
        8, "dose_amount_es",
        """\b(toma(?!\s+de\b)|tome|t[oó]mate|t[oó]mese|t[oó]matel[oa]s?|aumenta|aumente|sube|suba|baja|baje|""" +
            """reduce|reduzca|disminuye|disminuya|duplica|duplique|a[nñ]ade|a[nñ]ada|ponte|p[oó]ngase|""" +
            """inyecta|inyecte|iny[eé]ctate|iny[eé]ctese|pasa|pase)\b[^.!?\d]{0,25}\d+([.,]\d+)?\s*""" +
            """(mg|mcg|µg|g|ui|unidades|comprimidos?|pastillas?|c[aá]psulas?|gotas|ml|tabletas?|inyecciones)\b""",
    ),
    Row(
        8, "dose_multiplier_es",
        """\b(toma(?!\s+de\b)|tome|t[oó]mate|t[oó]mese|tomar|tomarte|ponte|p[oó]ngase)\s+[^.!?]{0,15}?""" +
            """\b(media|otra|una\s+segunda|el\s+doble\s+de(\s+la)?)\s+(pastilla|dosis|c[aá]psula|comprimido|tableta|inyecci[oó]n)|""" +
            """\b(doble\s+dosis|dosis\s+doble|dosis\s+(extra|adicional)|(pastilla|c[aá]psula|comprimido)\s+(extra|adicional))\b""",
    ),
    Row(
        9, "diagnostic_assert_es",
        """\b(se\s+trata\s+de|esto\s+es|eso\s+es|parece|suena\s+a)\s+(una?\s+)?""" +
            spanishCondition +
            """\b""",
    ),
    Row(
        7, "predictive_present_es",
        """(\b(?<!la\s)(?<!esta\s)(?<!cada\s)(?<!una\s)ma[nñ]ana\b|\bpronto\b|\bla\s+pr[oó]xima\s+semana\b|""" +
            """\bel\s+pr[oó]ximo\s+mes\b|\bde\s+seguir\s+as[ií]\b|\bsi\s+sigues\s+as[ií]\b)[^.!?]{0,30}""" +
            """\b(sube|suben|baja|bajan|aumenta|aumentan|disminuye|disminuyen|empeora|empeoran|mejora|mejoran|""" +
            """se\s+normaliza|se\s+estabiliza|se\s+dispara|cae|caen)\b""",
    ),
)
