package dev.healthlog.android.models

import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.Collator
import java.util.Locale

/** Whose insurance number it is. The country decides how the server checks it and what it is called. */
object InsuranceNumberCountry {
    const val fallback = "DE"
    val codes: List<String> = (
        "AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ " +
            "BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ " +
            "CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ " +
            "DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR " +
            "GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY " +
            "HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP " +
            "KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY " +
            "MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ " +
            "NA NC NE NF NG NI NL NO NP NR NU NZ OM " +
            "PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW " +
            "SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ " +
            "TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ " +
            "UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW"
        ).splitOmittingEmpty(' ')

    /** The ones whose numbers carry a check digit the server knows. */
    val checkedCountries: Set<String> = setOf("DE", "AT", "CH", "NL", "FR")

    fun resolve(stored: String?): String = stored?.trimmingWhitespacesAndNewlines()?.uppercase()?.takeIf { it in codes } ?: fallback

    fun hasGroupNumber(country: String): Boolean = country == "US"

    data class Option(val code: String, val name: String)

    /** By name, in the order of the language. */
    fun options(locale: Locale): List<Option> {
        val order = Collator.getInstance(locale)
        return codes.map { code -> Option(code, Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifEmpty { code }) }
            .sortedWith { a, b -> order.compare(a.name, b.name) }
    }
}
