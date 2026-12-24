package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

/**
 * The places that help, for the moment in which the server cannot be asked or
 * says nothing: whoever answers the ninth question of the PHQ-9 with yes sees
 * them in every case. The numbers are those of the server and of iOS, line for
 * line; a change belongs into all three.
 */
object CrisisResourceFallback {
    private fun own(set: CrisisResourceSet): List<CrisisResource> = set.resources.filter { it.id != "findahelpline" }

    /** The default. */
    internal val international = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
            CrisisResource(id = "euEmotionalSupport", contacts = listOf("116 123")),
        ),
    )

    internal val germany = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "telefonSeelsorge", contacts = listOf("0800 111 0 111", "0800 111 0 222", "telefonseelsorge.de")),
            CrisisResource(id = "nummerGegenKummer", contacts = listOf("116 111")),
            CrisisResource(id = "krisenchat", contacts = listOf("krisenchat.de")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    internal val austria = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "telefonSeelsorgeAt", contacts = listOf("142", "telefonseelsorge.at")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    internal val switzerland = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "dargeboteneHand", contacts = listOf("143", "143.ch")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** German without a country: the lines of all three. */
    internal val germanSpeaking = CrisisResourceSet(
        emergencyNumber = "112",
        resources = own(germany) + own(austria) + own(switzerland) + CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
    )

    internal val unitedStates = CrisisResourceSet(
        emergencyNumber = "911",
        resources = listOf(
            CrisisResource(id = "lifeline988", contacts = listOf("988")),
            CrisisResource(id = "crisisTextLine", contacts = listOf("Text HOME to 741741")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Only by the bare code of the country. */
    internal val brazil = CrisisResourceSet(
        emergencyNumber = "192",
        resources = listOf(
            CrisisResource(id = "cvv", contacts = listOf("188", "cvv.org.br/chat")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    internal val portugal = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "sns24", contacts = listOf("808 24 24 24")),
            CrisisResource(id = "sosVozAmiga", contacts = listOf("213 544 545", "sosvozamiga.org")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Portuguese without a country: 112 first, then Brazil with its own ambulance, then Portugal. */
    internal val portugueseSpeaking = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com"))) + own(brazil) +
            CrisisResource(id = "samu", contacts = listOf("192")) + own(portugal),
    )

    internal val netherlands = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "zelfmoordpreventie113", contacts = listOf("113", "0800-0113", "113.nl")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    internal val belgium = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "zelfmoordlijn1813", contacts = listOf("1813", "zelfmoord1813.be")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Also for Korean without a country. */
    internal val southKorea = CrisisResourceSet(
        emergencyNumber = "119",
        resources = listOf(
            CrisisResource(id = "suicidePrevention109", contacts = listOf("109")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Dutch without a country: the lines of both. */
    internal val dutchSpeaking = CrisisResourceSet(
        emergencyNumber = "112",
        resources = own(netherlands) + own(belgium) + CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
    )

    internal val mainlandChina = CrisisResourceSet(
        emergencyNumber = "120",
        resources = listOf(
            CrisisResource(id = "psychologicalAssistance12356", contacts = listOf("12356")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** 119 for the ambulance; no line of its own is named here. */
    internal val taiwan = CrisisResourceSet(
        emergencyNumber = "119",
        resources = listOf(CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com"))),
    )

    internal val hongKong = CrisisResourceSet(
        emergencyNumber = "999",
        resources = listOf(CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com"))),
    )

    internal val macao = CrisisResourceSet(
        emergencyNumber = "999",
        resources = listOf(CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com"))),
    )

    /** Also for French without a country. */
    internal val france = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "numero3114", contacts = listOf("3114", "3114.fr")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Also for Italian without a country. */
    internal val italy = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "telefonoAmico", contacts = listOf("02 2327 2327", "telefonoamico.it")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** Also for Polish without a country. */
    internal val poland = CrisisResourceSet(
        emergencyNumber = "112",
        resources = listOf(
            CrisisResource(id = "telefonZaufania116123", contacts = listOf("116 123")),
            CrisisResource(id = "telefonZaufania116111", contacts = listOf("116 111", "116111.pl")),
            CrisisResource(id = "findahelpline", contacts = listOf("findahelpline.com")),
        ),
    )

    /** By the country, whatever the language. */
    internal val byRegion: Map<String, CrisisResourceSet> = mapOf(
        "at" to austria,
        "be" to belgium,
        "br" to brazil,
        "ch" to switzerland,
        "cn" to mainlandChina,
        "de" to germany,
        "fr" to france,
        "hk" to hongKong,
        "it" to italy,
        "kr" to southKorea,
        "mo" to macao,
        "nl" to netherlands,
        "pl" to poland,
        "pt" to portugal,
        "tw" to taiwan,
        "us" to unitedStates,
    )

    /** The first part of two letters after the language: "en-be" gives "be", "zh-hant-tw" gives "tw". */
    internal fun regionSubtag(tag: String): String? = tag.split('-').drop(1).firstOrNull { part -> part.length == 2 && part.all { it in 'a'..'z' } }

    fun forLocale(locale: String?): CrisisResourceSet {
        val lc = locale.orEmpty().trimmingWhitespacesAndNewlines().lowercase().replace('_', '-')
        // Names the one Portuguese text of the web, not a country.
        if (lc == "pt-br") return portugueseSpeaking
        regionSubtag(lc)?.let { byRegion[it] }?.let { return it }
        if (lc in listOf("at", "ch", "us", "br", "be", "kr")) byRegion[lc]?.let { return it }
        return when (lc.split('-').first()) {
            "de" -> germanSpeaking
            "pt" -> portugueseSpeaking
            "nl" -> dutchSpeaking
            "ko" -> southKorea
            "fr" -> france
            "it" -> italy
            "pl" -> poland
            else -> international
        }
    }
}
