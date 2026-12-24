package dev.healthlog.android.services.pdf

import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import java.util.Locale

/** The languages a report can be written in. From `DoctorReportSpec.swift`. */
enum class ReportLocale(override val rawValue: String) : RawRepresentable {
    de("de"),
    en("en"),
    nl("nl"),
    ko("ko"),
    es("es"),
    ru("ru"),
    zhHans("zh-Hans"),
    ;

    val bcp47: String
        get() = rawValue

    /** What the export route takes. A server that would refuse the language gets English. No server is known to take Chinese yet. */
    fun exportServerCode(
        serverAcceptsDutch: Boolean,
        serverAcceptsKorean: Boolean = false,
        serverAcceptsSpanish: Boolean = false,
        serverAcceptsRussian: Boolean = false,
        serverAcceptsChinese: Boolean = false,
    ): String = when (this) {
        de, en -> rawValue
        nl -> if (serverAcceptsDutch) rawValue else en.rawValue
        ko -> if (serverAcceptsKorean) rawValue else en.rawValue
        es -> if (serverAcceptsSpanish) rawValue else en.rawValue
        ru -> if (serverAcceptsRussian) rawValue else en.rawValue
        zhHans -> if (serverAcceptsChinese) "zh-CN" else en.rawValue
    }

    fun exportServerCode(defaults: UserDefaults = UserDefaults.standard): String = exportServerCode(
        serverAcceptsDutch = KnownServerVersion.isAtLeast(dutchExportMinimumServerVersion, defaults),
        serverAcceptsKorean = KnownServerVersion.isAtLeast(koreanExportMinimumServerVersion, defaults),
        serverAcceptsSpanish = KnownServerVersion.isAtLeast(spanishExportMinimumServerVersion, defaults),
        serverAcceptsRussian = KnownServerVersion.isAtLeast(russianExportMinimumServerVersion, defaults),
    )

    /** The own name of the language: whoever chooses one for somebody else looks for that. */
    val endonym: String
        get() {
            if (this == zhHans) return "简体中文"
            val locale = Locale.forLanguageTag(rawValue)
            return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        }

    companion object {
        const val dutchExportMinimumServerVersion = "1.43.7"
        const val koreanExportMinimumServerVersion = "1.37.32"

        /** Spanish was there before Korean. */
        const val spanishExportMinimumServerVersion = koreanExportMinimumServerVersion
        const val russianExportMinimumServerVersion = "1.47.0"

        /** Swift: `init(_:)`. */
        fun of(language: AppLanguage): ReportLocale = entries.fromRawValue(language.rawValue) ?: en

        /** What the picker offers. iOS leaves out a language whose table its own renderer lacks; here the server writes the report. */
        val offered: List<ReportLocale>
            get() = entries
    }
}

// omitted: appLanguage, formattingLocale, foundationIdentifier: dates and numbers of the report the iPhone draws itself
