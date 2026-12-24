package dev.healthlog.android.util

import java.util.Locale

/** The language the interface renders in. Never one the app does not ship; English when nothing fits. */
enum class AppLanguage(override val rawValue: String) : RawRepresentable {
    de("de"),
    en("en"),
    nl("nl"),
    ko("ko"),
    es("es"),
    ;

    /** For formatting in this language, without a region. */
    val locale: Locale
        get() = Locale.forLanguageTag(rawValue)

    /** The `locale` for an endpoint that takes every interface language. */
    val serverCode: String
        get() = rawValue

    /**
     * The `locale` of a chat. An older server refuses a language it does not
     * know there; without the field it finds the one of the reader itself. A
     * version nobody knows counts as too old.
     */
    fun chatServerCode(serverAcceptsEveryLanguage: Boolean): String? = when (this) {
        de, en -> rawValue
        nl, ko, es -> serverCode.takeIf { serverAcceptsEveryLanguage }
    }

    fun chatServerCode(defaults: UserDefaults = UserDefaults.standard): String? =
        chatServerCode(serverAcceptsEveryLanguage = KnownServerVersion.isAtLeast(chatAllLanguagesMinimumServerVersion, defaults = defaults))

    /** The `Accept-Language` of every request. */
    val acceptLanguageHeader: String
        get() = rawValue

    /** `nl-BE`, `de-AT`; the language alone without a region. */
    val regionTag: String
        get() = regionTag(region = deviceRegion)

    internal fun regionTag(region: String?): String = if (region.isNullOrEmpty()) rawValue else "$rawValue-${region.uppercase()}"

    /** Language and region of the device when that pair exists, else the home of the language. */
    val formattingLocale: Locale
        get() = formattingLocale(region = deviceRegion)

    internal fun formattingLocale(region: String?): Locale {
        if (!region.isNullOrEmpty()) {
            val paired = Locale.forLanguageTag("$rawValue-${region.uppercase()}")
            if (paired in Locale.getAvailableLocales()) return paired
        }
        return Locale.forLanguageTag(homeLocaleIdentifier.replace('_', '-'))
    }

    internal val homeLocaleIdentifier: String
        get() = when (this) {
            de -> "de_DE"
            en -> "en_US"
            nl -> "nl_NL"
            ko -> "ko_KR"
            es -> "es_ES"
        }

    /** A locale in this language that writes day, month, year in this order. No Korean one does. */
    val dayMonthYearLocale: Locale
        get() = when (this) {
            de -> Locale.forLanguageTag("de-DE")
            en -> Locale.forLanguageTag("en-GB")
            nl -> Locale.forLanguageTag("nl-NL")
            ko -> Locale.forLanguageTag("en-GB")
            es -> Locale.forLanguageTag("es-ES")
        }

    /** A short day without a year: German writes the month as a number, the others name it. */
    val shortDayMonthTemplate: String
        get() = when (this) {
            de -> "dM"
            en, nl, ko, es -> "dMMM"
        }

    companion object {
        internal const val chatAllLanguagesMinimumServerVersion = "1.46.2"

        /** Tests only. */
        @Volatile
        internal var pinned: AppLanguage? = null

        val current: AppLanguage
            get() = pinned ?: resolve(Locale.getDefault())

        /** By the first part of the tag ("nl-BE", "de_AT"). Anything else reads English. */
        fun resolve(identifier: String?): AppLanguage = chosen(preferredLanguage = identifier) ?: en

        fun resolve(locale: Locale): AppLanguage = resolve(locale.language)

        /** The first language of the device when the app ships it, else null. */
        val deviceChoice: AppLanguage?
            get() = chosen(preferredLanguage = Locale.getDefault().toLanguageTag())

        fun chosen(preferredLanguage: String?): AppLanguage? =
            entries.fromRawValue(preferredLanguage?.lowercase()?.split('-', '_')?.firstOrNull { it.isNotEmpty() })

        /** A fact of the device: the interface language never implies a country. */
        internal val deviceRegion: String?
            get() = Locale.getDefault().country.ifEmpty { null }
    }
}

// omitted: pinnedPreferredLanguage: a test pins `Locale.getDefault()` instead
