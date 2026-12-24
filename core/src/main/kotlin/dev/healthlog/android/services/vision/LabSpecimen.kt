package dev.healthlog.android.services.vision

import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.text.Normalizer
import java.util.Locale

/**
 * The sample a printed name of a lab value states, where it states another one
 * than blood. "Urin-pH" on a report and a marker "pH" are two different things,
 * so an automatic match never joins names of different samples; by hand the
 * person may choose any marker.
 */
enum class LabSpecimen {
    urine,
    stool,
    saliva,
    cerebrospinalFluid,
    ;

    /**
     * The name a value of this sample is kept under: the printed one, with the
     * sample behind it where the name alone does not say it. The server files a
     * row by its name, so "Glukose" would reach the marker of the blood and
     * "Glukose (Urin)" does not.
     */
    fun naming(name: String): String {
        val trimmed = name.trimmingWhitespaces()
        return if (trimmed.isEmpty() || stated(trimmed) != null) name else "$trimmed ($label)"
    }

    /** The sample as a word, in every language one [stated] knows. */
    val label: String
        get() = localized(
            when (this) {
                urine -> "labs.specimen.urine"
                stool -> "labs.specimen.stool"
                saliva -> "labs.specimen.saliva"
                cerebrospinalFluid -> "labs.specimen.csf"
            },
        )

    companion object {
        /** Null where the text names no sample, which on a report means blood. */
        fun stated(`in`: String): LabSpecimen? {
            val folded = fold(`in`)
            val words = words(folded)
            for ((specimen, spellings) in names) {
                val named = words.withIndex().any { (index, word) ->
                    // "G-CSF" and "GM-CSF" are growth factors measured in blood.
                    if (word == "csf" && index > 0 && words[index - 1] in setOf("g", "gm", "m")) false else word in spellings
                }
                if (named) return specimen
            }
            if (statesUrineShorthand(folded) || words.any(::isUrineCompound)) return urine
            return compoundRoots.firstOrNull { (_, roots) -> words.any { word -> roots.any { it in word } } }?.first
        }

        /**
         * The sample of one printed reading: what its name says, then its line,
         * then the heading it stands under. A line that names blood itself
         * ("Glukose Serum", "Blutzucker") is not drawn into the heading above it.
         */
        fun of(name: String, line: String = "", section: String? = null): LabSpecimen? {
            (stated(name) ?: stated(line))?.let { return it }
            if (section == null) return null
            val inName = words(fold(name))
            val saysBlood = words(fold("$name $line")).any(::isBloodSample) || (namesBlood(inName) && !isBloodOnStrip(inName))
            return if (saysBlood) null else stated(section)
        }

        /** The sample a panel of a marker stands for. One that names blood as well ("Blut- und Urinwerte") stands for none. */
        fun ofPanel(panel: String): LabSpecimen? = if (namesBlood(words(fold(panel)))) null else stated(panel)

        // MARK: - Reading a text

        fun fold(text: String): String =
            Normalizer.normalize(Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT), Normalizer.Form.NFC)

        private val marks = Regex("\\p{Mn}+")

        private fun words(folded: String): List<String> = folded.split(notWord).filter { it.isNotEmpty() }

        private val notWord = Regex("[^\\p{L}\\p{N}]+")

        /** "Kreatinin i.U." and "Glukose (U)", but not the unit "8 I.U. / l". */
        private fun statesUrineShorthand(folded: String): Boolean = listOf("i.u.", "(u)").any { mark ->
            val at = folded.indexOf(mark)
            if (at < 0) return@any false
            val before = folded.take(at).lastOrNull { !it.isWhitespace() }
            val after = folded.drop(at + mark.length).firstOrNull { !it.isWhitespace() }
            before != null && !before.isDigit() && after != '/'
        }

        /** "Spontanurin", "Urinstatus", "Harnzucker". Not what is read from blood ("Harnstoff", "Harnsäure", Dutch "urinezuur"), and not "Purin" or "Taurin". */
        private fun isUrineCompound(word: String): Boolean {
            if (word.startsWith("urin") && !word.startsWith("urinez")) return true
            if (word.endsWith("harn") || harnCompounds.any(word::startsWith)) return true
            if (word.endsWith("urin") && !word.endsWith("purin") && !word.endsWith("taurin")) return true
            // Chinese writes compounds without a space ("尿蛋白"); urea, uric acid and a few blood values carry the same character.
            return "尿" in notUrineInChinese.fold(word) { rest, part -> rest.replace(part, "") }
        }

        private val names: List<Pair<LabSpecimen, Set<String>>> = listOf(
            urine to setOf("orina", "моча", "моче", "мочи"),
            stool to setOf("stool", "feces", "faeces", "ontlasting", "heces", "кал", "кале", "кала"),
            saliva to setOf("speichel", "saliva", "speeksel", "слюна", "слюне"),
            cerebrospinalFluid to setOf("csf", "lcr", "ликвор", "ликворе"),
        )

        /** Parts of a word that name a sample wherever they stand in it. */
        private val compoundRoots: List<Pair<LabSpecimen, List<String>>> = listOf(
            urine to listOf("소변", "요단백", "요당", "요비중", "요잠혈", "요검사", "요크레아티닌", "요알부민"),
            stool to listOf("stuhl", "대변", "粪", "大便"),
            saliva to listOf("타액", "唾液"),
            cerebrospinalFluid to listOf("liquor", "뇌척수액", "脑脊液"),
        )

        private val harnCompounds = listOf(
            "harnstatus", "harnsediment", "harnzucker", "harneiwei", "harnprotein", "harnglu", "harnkultur",
            "harnanalyse", "harnuntersuchung", "harnprobe", "harnkreatinin", "harnalbumin", "harnph", "harnwert",
        )

        private val notUrineInChinese = listOf("糖尿病", "尿素", "尿酸", "尿苷", "尿嘧啶", "尿激酶")

        // MARK: - Blood

        /** Whether one of the words names blood or a sample taken from it. */
        private fun namesBlood(words: List<String>): Boolean = words.any { word -> isBloodSample(word) || bloodRoots.any { it in word } }

        /** "Serum", "EDTA", "Citratplasma". Not "Mycoplasma". */
        private fun isBloodSample(word: String): Boolean = word in bloodSamples || word.startsWith("serum") || word.endsWith("serum") ||
            (word.endsWith("plasma") && !word.endsWith("oplasma") && !word.endsWith("aplasma"))

        /** "Blut" or "Blut (Hb)" alone is a value of the urine strip, "Okkultes Blut" one of a stool test. */
        private fun isBloodOnStrip(words: List<String>): Boolean =
            words.any { it in bloodOnStrip } && words.all { it in bloodOnStrip || it in besideBloodOnStrip }

        private val bloodSamples = setOf(
            "vollblut", "plasma", "edta", "suero", "сыворотка", "сыворотке", "плазма", "плазме", "혈청", "혈장", "전혈",
            "血清", "血浆", "全血",
        )

        private val bloodRoots = listOf("blut", "blood", "bloed", "sangre", "혈액", "кров", "血液")
        private val bloodOnStrip = setOf("blut", "blood", "bloed", "sangre")
        private val besideBloodOnStrip = setOf(
            "hb", "hamoglobin", "haemoglobin", "hemoglobin", "ery", "erythrozyten", "erythrocytes", "okkult", "okkultes",
            "occult", "occulte", "oculta",
        )
    }
}

// omitted: LabSection, blood, unsure, after, isHeading, heading, isUnsure, bloodParts, openers, persons, prepositions, urineParts, isMaterialLabel, materialLabels: the headings of a report read on the phone; here the server reads it and its rows have no lines
