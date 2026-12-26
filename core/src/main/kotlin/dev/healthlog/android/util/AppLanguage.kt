package dev.healthlog.android.util

import java.util.Locale

/** The language the interface renders in. Never one the app does not ship; English when nothing fits. */
enum class AppLanguage(override val rawValue: String) : RawRepresentable {
    de("de"),
    en("en"),
    nl("nl"),
    ko("ko"),
    es("es"),
    ru("ru"),

    /** Simplified Chinese. The raw value names the texts, the server calls it `zh-CN`; see [serverCode]. */
    zhHans("zh-Hans"),
    ;

    /** For formatting in this language, without a region. */
    val locale: Locale
        get() = Locale.forLanguageTag(rawValue)

    /** The `locale` for an endpoint that takes every interface language. It answers a tag it does not know with a 422. */
    val serverCode: String
        get() = when (this) {
            de, en, nl, ko, es, ru -> rawValue
            zhHans -> "zh-CN"
        }

    /**
     * The `locale` of a chat. An older server refuses a language it does not
     * know there; without the field it finds the one of the reader itself. A
     * version nobody knows counts as too old.
     */
    fun chatServerCode(serverAcceptsEveryLanguage: Boolean): String? = when (this) {
        de, en -> rawValue
        nl, ko, es, ru, zhHans -> serverCode.takeIf { serverAcceptsEveryLanguage }
    }

    fun chatServerCode(defaults: UserDefaults = UserDefaults.standard): String? =
        chatServerCode(serverAcceptsEveryLanguage = KnownServerVersion.isAtLeast(chatAllLanguagesMinimumServerVersion, defaults = defaults))

    /** The `Accept-Language` of every request. The server reads `zh-Hans` there itself. */
    val acceptLanguageHeader: String
        get() = rawValue

    /** `nl-BE`, `de-AT`, `zh-Hans-CN`; the language alone without a region. */
    val regionTag: String
        get() = regionTag(region = deviceRegion)

    internal fun regionTag(region: String?): String = if (region.isNullOrEmpty()) rawValue else "$rawValue-${region.uppercase()}"

    /** Language and region of the device when that pair exists, else the home of the language. */
    val formattingLocale: Locale
        get() = formattingLocale(region = deviceRegion)

    internal fun formattingLocale(region: String?): Locale {
        // iOS knows no pair of `zh-Hans` and a region, so Chinese always formats at home.
        if (!region.isNullOrEmpty() && this != zhHans) {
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
            ru -> "ru_RU"
            zhHans -> "zh_CN"
        }

    /** A locale in this language that writes day, month, year in this order. No Korean and no Chinese one does. */
    val dayMonthYearLocale: Locale
        get() = when (this) {
            de -> Locale.forLanguageTag("de-DE")
            en -> Locale.forLanguageTag("en-GB")
            nl -> Locale.forLanguageTag("nl-NL")
            ko -> Locale.forLanguageTag("en-GB")
            es -> Locale.forLanguageTag("es-ES")
            ru -> Locale.forLanguageTag("ru-RU")
            zhHans -> Locale.forLanguageTag("en-GB")
        }

    /** Whether a date is written year first, whatever order the person picked. */
    val spellsDateYearFirst: Boolean
        get() = when (this) {
            ko, zhHans -> true
            de, en, nl, es, ru -> false
        }

    /** A short day without a year: German writes the month as a number, the others name it, Chinese in front of the day. */
    val shortDayMonthTemplate: String
        get() = when (this) {
            de -> "dM"
            en, nl, ko, es, ru -> "dMMM"
            zhHans -> "MMMd"
        }

    companion object {
        internal const val chatAllLanguagesMinimumServerVersion = "1.46.2"

        /** Tests only. */
        @Volatile
        internal var pinned: AppLanguage? = null

        val current: AppLanguage
            get() = pinned ?: resolve(Locale.getDefault().toLanguageTag())

        /** By the tag ("nl-BE", "de_AT", "zh-Hans-CN"). Anything else reads English. */
        fun resolve(identifier: String?): AppLanguage = chosen(preferredLanguage = identifier) ?: en

        /** "zh_Hans_CN" is `[zh, hans, cn]`. */
        internal fun subtags(of: String): List<String> = of.lowercase().split('-', '_').filter { it.isNotEmpty() }

        /** The first part decides, except for Chinese: "zh" alone names no language of the app. */
        internal fun match(subtags: List<String>): AppLanguage? {
            val primary = subtags.firstOrNull() ?: return null
            return entries.fromRawValue(primary) ?: chinese(subtags)
        }

        /** Only Simplified is shipped. A reader of Traditional keeps English instead of a script nobody asked for. */
        internal fun chinese(subtags: List<String>): AppLanguage? {
            if (subtags.firstOrNull() != "zh") return null
            val rest = subtags.drop(1)
            if ("hans" in rest) return zhHans
            if ("hant" in rest) return null
            if (rest.any { it == "tw" || it == "hk" || it == "mo" }) return null
            // A bare `zh`, the mainland, Singapore, or a region without texts of its own. The server reads them the same way.
            return zhHans
        }

        fun resolve(locale: Locale): AppLanguage = resolve(locale.language)

        /** The first language of the device when the app ships it, else null. */
        val deviceChoice: AppLanguage?
            get() = chosen(preferredLanguage = Locale.getDefault().toLanguageTag())

        fun chosen(preferredLanguage: String?): AppLanguage? = preferredLanguage?.let { match(subtags(of = it)) }

        /** A fact of the device: the interface language never implies a country. */
        internal val deviceRegion: String?
            get() = (listOf(Locale.getDefault()) + deviceLocales()).firstOrNull { it.country.isNotEmpty() }?.country

        /**
         * Every language of the phone, set by the app at its start. A language chosen for this app alone comes without a
         * country and stands before them, and with the country went the number to call in a crisis.
         */
        @Volatile
        var deviceLocales: () -> List<Locale> = { emptyList() }
    }
}

// omitted: pinnedPreferredLanguage: a test pins `Locale.getDefault()` instead
