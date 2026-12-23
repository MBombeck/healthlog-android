package dev.healthlog.android.designsystem

import dev.healthlog.android.util.HLNumberFormat
import java.util.Locale

/**
 * How iOS writes numbers, clocks and short durations in the five languages of
 * the interface, for every region they pair with: English on a phone in Germany
 * is `en_DE`.
 *
 * Android's ICU cannot answer this. Each release brings its own language data,
 * many pairs are missing in all of them (`en_FR` writes numbers as in the
 * United States), and Apple keeps signs of its own. So the pairs stand here, as
 * measured: the group `regions` of tools/vectors holds the answer of the Swift
 * code for each one. A region that is not listed is formatted by ICU.
 */
internal object AppleRegions {
    private fun regions(text: String): Set<String> = text.split(' ').toSet()

    private val homes = mapOf("de" to "DE", "en" to "US", "nl" to "NL", "ko" to "KR", "es" to "ES")

    private val englishTwelveHours = regions(
        "AE AG AL AR AS AU BB BD BM BN BS CA CL CO CY DM ER FJ FM GD GH GM GR GU GY HK IN JM KI KN KR KY LC LR LS " +
            "MH MO MP MW MX MY NA NZ PG PH PK PR PW SA SB SD SG SL SS SZ TC TO TT TW UM US VC VG VI VU WS ZM",
    )
    private val englishTwentyFourHours = regions(
        "AI AT BE BG BI BR BW BZ CC CH CK CM CN CV CX CZ DE DG DK EE ES FI FK FR GB GE GG GI GS HU ID IE IL IM IO IT JE JP " +
            "KE LT LV MG MM MS MT MU MV NF NG NL NO NR NU PL PN PT RO RU RW SC SE SH SI SK SX TH TK TR TV TZ UA UG ZA ZW",
    )
    private val caribbean = regions("AG BB BM BS DM GD GY KN KY LC TC TT VC VI")
    private val spanishTwelveHours =
        regions("AR BO CA CL CO CR CU DO EC GT HN MX NI PA PE PH PR PY SV US UY VE VG") + caribbean
    private val spanishTwentyFourHours = regions("BQ BR BZ CW EA ES GQ HT IC")

    private val known: Map<String, Set<String>> = mapOf(
        "de" to regions("AT BE CH DE IT LI LU"),
        "en" to englishTwelveHours + englishTwentyFourHours,
        "nl" to regions("AW BE BQ CW NL SR SX"),
        "ko" to regions("CN KP KR"),
        "es" to spanishTwelveHours + spanishTwentyFourHours,
    )

    /** The region of [locale], the home of its language without one, null for a pair that is not listed. */
    private fun region(locale: Locale): String? =
        locale.country.ifEmpty { homes[locale.language].orEmpty() }.takeIf { it in known[locale.language].orEmpty() }

    // Numbers

    private val points = Locale.US
    private val commas = Locale.forLanguageTag("nl-NL")
    private val spaces = Locale.forLanguageTag("cs-CZ")
    private val narrowSpaces = Locale.FRANCE
    private val apostrophes = Locale.forLanguageTag("de-CH")
    private val lakhs = Locale.forLanguageTag("en-IN")

    private val englishCommas = regions("AR AT BE BR CL CO DE DK ES GR ID IT NL PL RO SI TR")
    private val englishSpaces = regions("AL BG CV CZ EE FI HU LT LV NO PT RU SE SK UA ZA")
    private val englishPercentGap = regions("AR AT CL CO CZ DE DK FI FR LT NO RU SE SK")
    private val spanishHome = regions("EA ES GQ IC PH")
    private val spanishCommas = regions("AR BO BQ CL CO CR CW EC PY UY VE")

    /** A language and region that writes its numbers the same way and that every Android knows. */
    fun numbers(locale: Locale): Locale {
        val region = region(locale) ?: return locale
        return when (locale.language) {
            "de" -> when (region) {
                "AT" -> spaces
                "CH", "LI" -> apostrophes
                else -> Locale.GERMANY
            }
            "en" -> when (region) {
                in englishCommas -> commas
                in englishSpaces -> spaces
                "FR", "GE" -> narrowSpaces
                "BD", "IN" -> lakhs
                "CH" -> apostrophes
                else -> points
            }
            "nl" -> commas
            "es" -> when (region) {
                in spanishHome -> Locale.forLanguageTag("es-ES")
                in spanishCommas -> commas
                "HT" -> narrowSpaces
                else -> points
            }
            else -> points
        }
    }

    /** The same for the percent sign. */
    fun percent(locale: Locale): Locale {
        val region = region(locale) ?: return locale
        val gap = when (locale.language) {
            "de" -> region != "CH" && region != "LI"
            "en" -> region in englishPercentGap
            "es" -> region in spanishHome
            else -> false
        }
        return when {
            gap -> Locale.GERMANY
            locale.language == "en" && region == "TR" -> Locale.forLanguageTag("tr-TR")
            else -> points
        }
    }

    // Clocks

    private val englishUnpadded = regions("FI HU IL JP MX")
    private val spanishUnpadded = regions("CO EA ES GQ IC MX PH")
    private val spanishDots = regions("BQ BR BZ CL CO CU CW HT US VG") + caribbean

    /** Null where ICU has to answer. The hours follow the `hc` of [locale], else its region. */
    fun clock(hour: Int, minute: Int, second: Int?, locale: Locale): String? {
        val region = region(locale) ?: return null
        val language = locale.language
        val forced = locale.getUnicodeLocaleType("hc")
        val twelve = if (forced != null) forced == "h12" else hasTwelveHours(language, region)
        val dots = language == "en" && (region == "DK" || region == "FI" || region == "ID")
        val rest = listOfNotNull(minute, second).joinToString("") { (if (dots) "." else ":") + it.twoDigits() }
        if (!twelve) {
            val unpadded = language == "en" && region in englishUnpadded || language == "es" && region in spanishUnpadded
            return (if (unpadded) hour.toString() else hour.twoDigits()) + rest
        }
        val time = (if (hour % 12 == 0) 12 else hour % 12).toString() + rest
        val narrow = HLNumberFormat.narrowNoBreakSpace
        val mark = half(isMorning = hour < 12, language = language, region = region)
        return when {
            language == "ko" -> "$mark $time"
            language == "en" && region == "HU" -> mark + narrow + time
            language == "es" && forced == null && (region == "CA" || region in caribbean) -> "$time $mark"
            else -> time + narrow + mark
        }
    }

    /**
     * The clock behind a date. Behind a date with its year iOS does not pad the
     * hour ("1.3.2026, 8:00", but "1. März, 08:00"), unless a language with
     * twelve hours was asked for twenty-four.
     */
    fun clockAfterDate(hour: Int, minute: Int, withYear: Boolean, locale: Locale): String? {
        val region = region(locale) ?: return null
        val clock = clock(hour, minute, null, locale) ?: return null
        val isPadded = clock[0] == '0' && clock[1].isDigit()
        return if (withYear && isPadded && !hasTwelveHours(locale.language, region)) clock.drop(1) else clock
    }

    /** What stands between a date of [skeleton] and its clock. */
    fun joint(skeleton: String, locale: Locale): String {
        val inWords = "MMMM" in skeleton
        return when (locale.language) {
            "de" -> if (inWords) " um " else ", "
            "en" -> if ("MMM" in skeleton) " at " else ", "
            // Not behind the day of the week.
            "es" -> if (inWords && "EEEE" !in skeleton) " a las " else ", "
            "nl" -> if (inWords) " om " else ", "
            "ko" -> " "
            else -> ", "
        }
    }

    private fun hasTwelveHours(language: String, region: String): Boolean = when (language) {
        "en" -> region in englishTwelveHours
        "es" -> region in spanishTwelveHours
        "ko" -> region != "CN"
        else -> false
    }

    private fun half(isMorning: Boolean, language: String, region: String): String = when {
        language == "ko" -> if (isMorning) "오전" else "오후"
        region == "MX" && language == "es" || language == "en" && (region == "GB" || region == "AU") -> if (isMorning) "am" else "pm"
        language == "es" && region in spanishDots || language == "en" && (region == "IE" || region == "MX") ->
            if (isMorning) "a.m." else "p.m."
        language == "es" -> (if (isMorning) "a." else "p.") + HLNumberFormat.narrowNoBreakSpace + "m."
        else -> if (isMorning) "AM" else "PM"
    }

    private fun Int.twoDigits(): String = toString().padStart(2, '0')

    // Durations

    private val americanHours = regions("AE AS BI CL CN CO GU JP KR MH MP MX PH PR SA TR TW UM US VI")

    /** English hours and minutes, null where ICU has to answer. The other four languages agree with it. */
    fun duration(amount: Int, isHours: Boolean, locale: Locale): String? {
        if (locale.language != "en") return null
        val region = region(locale) ?: return null
        val word = when {
            isHours -> if (amount == 1 || region in americanHours) "hr" else "hrs"
            amount == 1 -> "min"
            region == "CA" -> "mins"
            region == "AU" -> "min."
            else -> "min"
        }
        return "$amount $word"
    }
}
