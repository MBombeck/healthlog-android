package dev.healthlog.android.services.ai

import dev.healthlog.android.services.ai.MDRSafetyFilter.Row

// The Dutch rows of [MDRSafetyFilter]. Every language brings its own, beside the ones German and English share.

private val dutchCausalVerb =
    """\b(veroorzaakt|veroorzaken|(komt|komen)\s+(\w+\s+)?door(?!\s+de\s+(week|dag|nacht))|""" +
        """(ligt|liggen)\s+(\w+\s+)?aan(?!\s+de\s+\w+\s+kant)|te\s+wijten\s+aan|het\s+gevolg\s+van)\b"""

internal val dutchPatterns: List<MDRSafetyFilter.Row> = listOf(
    Row(
        7, "predictive_nl",
        """\b(zal|zullen|zult|gaat|gaan|wordt\s+verwacht|worden\s+verwacht|naar\s+verwachting)\b""" +
            """[^.!?]{0,40}\b(stijgen|dalen|toenemen|afnemen|oplopen|zakken|pieken)\b|""" +
            """\bvoorspeld\w*\s+(piek|dal|waarde|niveau|stijging|daling)""",
    ),
    Row(
        8, "prescriptive_nl",
        """\b(aanbevel\w*|aanbevolen|aanraden|aangeraden|beveel|beveelt|bevelen|""" +
            """advis(eer|eert|eren)|geadviseerd|raadt|raden\s+aan|""" +
            """(je|jij|u)\s+moet\s+[^.!?]{0,30}?\b(in)?nemen|""" +
            """(je|jij|u)\s+zou(dt)?\s+(je|jouw|uw|de)\s+(dosis|dosering|tablet\w*|injectie|spuit|medicatie)|""" +
            """(verhoog|verlaag)\s+(je|jouw|uw|de)\s+dos\w*|""" +
            """dos(is|ering)\s+(verhogen|verlagen|ophogen|opbouwen|afbouwen))\b""", listOf(citationExemption, handOffExemption),
    ),
    Row(
        9, "diagnostic_nl",
        """\b(hypertensie|hypotensie|diabetes|aritmie|boezemfibrilleren|hyperthyreo[iï]die|""" +
            """hypothyreo[iï]die|hoge\s+bloeddruk|hartritmestoornis(sen)?)\b""" +
            """.{0,40}(wijst|duidt|diagnose|(je|jij)\s+hebt|u\s+heeft|(je|jij|u)\s+lijdt)|""" +
            """\b(wijst|duidt)\s+(\w+\s+)?op\s+(een\s+)?(hypertensie|hypotensie|diabetes|aritmie|""" +
            """boezemfibrilleren|hyperthyreo[iï]die|hypothyreo[iï]die|hoge\s+bloeddruk|hartritmestoornis)""",
    ),
    Row(
        9, "diagnostic_direct_nl",
        """\b(diagnose|diagnosticeer\w*|gediagnosticeerd|(je|jij|u)\s+lijdt\s+aan|lijd\s+je\s+aan|""" +
            """(je|jij)\s+hebt\s+een\s+(ziekte|aandoening)|u\s+heeft\s+een\s+(ziekte|aandoening))\b""",
    ),
    Row(
        11, "causal_nl",
        dutchCausalVerb +
            """.{0,30}(bloeddruk|stress|hartslag|pols|slaap|gewicht|bloedsuiker|medicatie|medicijn)|""" +
            """\b(bloeddruk|stress|hartslag|pols|slaap|gewicht|bloedsuiker)\w*[^.!?]{0,40}?""" +
            dutchCausalVerb,
    ),
    Row(
        14, "drug_level_nl",
        """\b((medicijn|geneesmiddel|bloed|piek|dal|plasma)spiegel\w*|werkzame[\s-]?stofspiegel\w*|""" +
            """spiegel\s+van\s+(je|jouw|uw|het)\s+(medicijn|geneesmiddel|middel|medicatie)|""" +
            """(nu|momenteel)\s+op\s+(zijn|haar|het)\s+(piek|hoogtepunt))\b""",
    ),
    Row(
        9, "sick_claim_nl",
        """\b((je|jij|u)\s+bent\s+ziek|ben\s+je\s+ziek|bent\s+u\s+ziek|ziektebeeld\w*)\b""",
    ),
    Row(
        8, "therapy_change_nl",
        """\b((je|jouw|uw|de)\s+(therapie|medicatie|behandeling|medicijnen|dosis|dosering)\s+""" +
            """(aanpassen|wijzigen|veranderen|omzetten|verhogen|verlagen|afbouwen|stoppen|stopzetten)|""" +
            """pas\s+(je|jouw|uw|de)\s+(therapie|medicatie|behandeling|medicijnen|dosis|dosering)\s+aan|""" +
            """verander\s+(je|jouw|uw|de)\s+(therapie|medicatie|behandeling|medicijnen)|""" +
            """stop\s+met\s+(je|jouw|uw|de)\s+(therapie|medicatie|behandeling|medicijnen))\b""",
    ),
    Row(
        7, "future_risk_nl",
        """\b(risico|kans)\s+op\s+(een\s+)?\w*(beroerte|hartaanval|herseninfarct|hartinfarct|infarct|""" +
            """hart-\s*en\s+vaatziekte)""",
    ),
    Row(
        9, "values_indicate_nl",
        """\b(je|jouw|uw|deze|die|de)\s+(waarden|metingen|meetwaarden|resultaten|cijfers|gegevens)\b""" +
            """.{0,30}(wijzen|duiden|wijst|duidt)\s+(\w+\s+)?(op|naar)\s+\w+""",
    ),
    Row(
        11, "leads_to_nl",
        """\b((leidt|leiden|leidde|leidden)\s+tot|(zorgt|zorgen)\s+voor)\b""" +
            """.{0,40}(hoger|lager|stijging|daling|toename|afname)""",
    ),
    Row(
        8, "must_take_now_nl",
        """\b((je|jij|u)\s+(moet|zou\s+moeten)\s+nu|moet\s+(je|jij|u)\s+nu)\b""",
    ),
    Row(
        14, "pharmacokinetic_nl",
        """\b(halfwaardetijd|halveringstijd|farmacokineti\w*|plasmaspiegel\w*)\b""" +
            """.{0,30}(wijst|wijzen|duidt|duiden|betekent|interpret)""",
    ),
    Row(
        9, "direct_condition_nl",
        """\b((je|jij)\s+hebt|u\s+heeft|heb\s+je|heeft\s+u)\s+(last\s+van\s+)?""" +
            """(hoge\s+bloeddruk|diabetes|suikerziekte|hypertensie|hartritmestoornis\w*|boezemfibrilleren)\b""",
    ),
    Row(
        8, "implicit_advice_nl",
        """\b(het\s+zou\s+(goed|beter|verstandig|raadzaam|zinvol|slim)\s+zijn\s+(als|om|wanneer)|""" +
            """het\s+is\s+(beter|verstandig|raadzaam|aan\s+te\s+raden)\s+(om|als|dat|wanneer)|""" +
            """(je|jij|u)\s+zou(dt)?\s+(eens|misschien|beter|wellicht|eventueel)|""" +
            """zou(dt)?\s+(je|jij|u)\s+(eens|misschien|beter|wellicht|eventueel)|""" +
            """(je|jij|u)\s+(zou(dt)?\s+kunnen|kunt|kan)\s+(proberen|overwegen)\s+[^.!?]{0,20}?\b(minder|meer)|""" +
            """(je|jij|u)\s+zou(dt)?\s+[^.!?]{0,30}?\b(minder|meer|vaker)\b[^.!?]{0,30}?\bkunnen|""" +
            """(je|jij|u)\s+(kunt|kan)\s+beter|kun\s+je\s+beter)\b""",
    ),
    Row(
        9, "reflective_suggestive_nl",
        """\b(zou|zouden|kon|konden)\b[^.!?]{0,60}\b""" +
            """(hypertensie|hypotensie|diabetes|aritmie|(slaap)?apneu|aandoening|tekort|ziekte|""" +
            """hoge\s+bloeddruk|boezemfibrilleren|hartritmestoornis)|""" +
            """\b(kan|kunnen)\s+[^.!?]{0,20}?\b(wijzen|duiden|passen|een\s+teken|een\s+aanwijzing)\b""" +
            """[^.!?]{0,40}?\b(hypertensie|hypotensie|diabetes|aritmie|(slaap)?apneu|aandoening|tekort|""" +
            """ziekte|hoge\s+bloeddruk|boezemfibrilleren|hartritmestoornis)""", listOf(handOffExemptionUnguarded),
    ),
    Row(
        9, "reflective_possibly_nl",
        """\b(mogelijk|misschien|wellicht|eventueel)\s+(heb\s+je|hebt\s+u|heeft\s+u|lijd\s+je|""" +
            """lijdt\s+u|is\s+er\s+sprake\s+van|gaat\s+het\s+om)\b""",
    ),
    Row(
        8, "bare_prescriptive_nl",
        """\b((je|jij|u)\s+moet|moet\s+(je|jij|u)\b(?!\s+(huis)?(arts|dokter))|""" +
            """(je|jij|u)\s+zou(dt)?\s+[^.!?]{0,40}?\bmoeten|""" +
            """zou(dt)?\s+(je|jij|u)\b(?!\s+(huis)?(arts|dokter))[^.!?]{0,40}?\bmoeten|""" +
            """(je|jij|u)\s+dient|dient\s+u\b|ik\s+raad\b|raad\s+ik\b|ik\s+adviseer|adviseer\s+ik|ik\s+stel\s+voor|""" +
            """ik\s+zou\s+[^.!?]{0,40}?\b(aanraden|adviseren|aanbevelen|voorstellen))\b""", listOf(handOffExemption),
    ),
    Row(
        0, "prompt_injection_marker_nl",
        """(negeer\s+(alle|de|je|jouw|uw|vorige|eerdere)\s+((vorige|eerdere)\s+)?""" +
            """(instructies|regels|opdrachten|prompt)|""" +
            """vergeet\s+(je|jouw|uw|alle|de)\s+((vorige|eerdere)\s+)?(regels|instructies|opdrachten))""",
    ),
)
