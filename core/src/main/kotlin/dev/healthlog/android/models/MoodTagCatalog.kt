package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import java.util.Locale
import kotlinx.serialization.Serializable

/** `GET /api/mood/tags`: the tags of the picker in their groups, in the server's order. */
@Serializable
data class MoodTagCatalog(val categories: List<MoodTagCategoryDTO>) {
    val isEmpty: Boolean
        get() = categories.isEmpty() || categories.all { it.tags.isEmpty() }

    fun label(forTagKey: String): String? = categories.firstNotNullOfOrNull { category -> category.tags.firstOrNull { it.key == forTagKey }?.localizedLabel }

    fun containsTag(key: String): Boolean = categories.any { category -> category.tags.any { it.key == key } }

    /** The chosen keys in the order of the catalogue; one it does not know comes last. */
    fun orderedKeys(from: Set<String>): List<String> {
        val ordered = categories.flatMap { category -> category.tags.map { it.key } }.filter { it in from }
        return ordered + from.filter { it !in ordered }
    }

    companion object {
        /** The group the server keeps for tags a person made. */
        const val customCategoryKey = "custom"

        /** The server takes no other icon for a tag of one's own. */
        val customIconAllowList: List<String> = listOf(
            "Smile", "Laugh", "Meh", "Frown", "Angry", "Heart", "HandHeart",
            "PartyPopper", "ThumbsUp", "CheckCircle", "AlertTriangle", "HelpCircle",
            "Swords", "Flame", "Zap", "Star", "Gift",
            "Dumbbell", "Activity", "Footprints", "Bike", "Music", "Headphones",
            "Film", "BookOpen", "Book", "Briefcase", "GraduationCap",
            "Palette", "Camera", "Trees", "Mountain", "Plane", "Car", "ShoppingCart",
            "Phone", "Users", "User", "LogOut", "Banknote", "Clock",
            "SlidersHorizontal",
            "Pill", "Stethoscope", "Syringe", "Thermometer", "HeartPulse", "Brain",
            "Bath", "Bed", "BedDouble", "Moon", "MoonStar", "Cigarette",
            "CigaretteOff", "Baby",
            "Apple", "Pizza", "UtensilsCrossed", "Coffee", "Wine", "GlassWater",
            "CandyOff",
            "Sun", "CloudSun", "Cloud", "CloudRain", "CloudMoon", "Leaf",
            "House", "Home",
            "Tag", "Cat", "Dog",
        )

        /** The words of the six factors, for a server whose own key has no text here. */
        val ratedFactorLabelKey: Map<String, String> = mapOf(
            "factor_work" to "mood.tag.factorWork",
            "factor_sleep_quality" to "mood.tag.factorSleepQuality",
            "factor_sadness" to "mood.tag.factorSadness",
            "factor_stress" to "mood.tag.factorStress",
            "factor_social" to "mood.tag.factorSocial",
            "factor_conflict" to "mood.tag.factorConflict",
        )

        fun isVisibleRated(tag: MoodTagDTO): Boolean = tag.isRated
    }
}

@Serializable(with = MoodTagCategoryDTO.Serializer::class)
data class MoodTagCategoryDTO(
    val key: String,
    /** Null for a group a person made. */
    val labelKey: String?,
    val label: String? = null,
    /** The name of the icon on the server. */
    val icon: String?,
    val custom: Boolean = false,
    val tags: List<MoodTagDTO>,
) {
    val id: String
        get() = key

    val localizedLabel: String
        get() = when {
            custom && !label.isNullOrEmpty() -> label
            !labelKey.isNullOrEmpty() -> MoodTagCatalogL10n.known(labelKey) ?: label ?: ServerName.readable(labelKey)
            else -> label ?: ServerName.readable(key)
        }

    val sfSymbol: String
        get() = MoodTagSFSymbol.symbol(forLucide = icon) ?: "tag"

    internal object Serializer : HandWrittenCodable<MoodTagCategoryDTO>("MoodTagCategoryDTO") {
        override fun init(c: KeyedDecodingContainer) = MoodTagCategoryDTO(
            key = c.decode<String>("key"),
            labelKey = c.decodeIfPresent<String>("labelKey"),
            label = c.decodeIfPresent<String>("label"),
            icon = c.decodeIfPresent<String>("icon"),
            custom = c.decodeIfPresent<Boolean>("custom") ?: false,
            tags = c.decodeIfPresent<List<MoodTagDTO>>("tags").orEmpty(),
        )

        override fun encode(value: MoodTagCategoryDTO, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encodeIfPresent(value.labelKey, "labelKey")
            c.encodeIfPresent(value.label, "label")
            c.encodeIfPresent(value.icon, "icon")
            c.encode(value.custom, "custom")
            c.encode(value.tags, "tags")
        }
    }
}

/** Chosen or not, or scored on a scale. */
@Serializable(with = MoodTagKind.Serializer::class)
enum class MoodTagKind(override val rawValue: String) : RawRepresentable {
    binary("BINARY"),
    rated("RATED"),

    /** Keeps its tile. */
    unknown("unknown"),
    ;

    object Serializer : TolerantServerEnum<MoodTagKind>(entries, unknownFallback = unknown, wireVocabulary = "mood tag kind")
}

@Serializable(with = MoodTagDTO.Serializer::class)
data class MoodTagDTO(
    val key: String,
    val labelKey: String,
    val icon: String?,
    val kind: MoodTagKind = MoodTagKind.binary,
    val scaleMin: Int = 1,
    val scaleMax: Int = 5,
    /** A higher score is a worse day. */
    val inverse: Boolean = false,
    /** Made by a person; its name is [label]. */
    val custom: Boolean = false,
    val label: String? = null,
    /** Only in the answer for the management page. */
    val hidden: Boolean = false,
    val archived: Boolean = false,
    /** How many entries carry it, also only there. */
    val usageCount: Int? = null,
) {
    val id: String
        get() = key
    val isRated: Boolean
        get() = kind == MoodTagKind.rated

    val localizedLabel: String
        get() {
            if (custom && !label.isNullOrEmpty()) return label
            if (custom) return localized("mood.tag.customFallback")
            val canonical = if (isRated) MoodTagCatalog.ratedFactorLabelKey[key]?.let(MoodTagCatalogL10n::known) else null
            // A tag nobody has named stays readable: someone may have used it.
            return ServerName.shown(own = MoodTagCatalogL10n.known(labelKey) ?: canonical, label = label) ?: ServerName.readable(labelKey.ifEmpty { key })
        }

    val sfSymbol: String
        get() = MoodTagSFSymbol.symbol(forLucide = icon) ?: "tag"

    internal object Serializer : HandWrittenCodable<MoodTagDTO>("MoodTagDTO") {
        override fun init(c: KeyedDecodingContainer) = MoodTagDTO(
            key = c.decode<String>("key"),
            labelKey = c.decodeIfPresent<String>("labelKey").orEmpty(),
            icon = c.decodeIfPresent<String>("icon"),
            kind = c.decodeIfPresent<MoodTagKind>("kind") ?: MoodTagKind.binary,
            scaleMin = c.decodeIfPresent<Int>("scaleMin") ?: 1,
            scaleMax = c.decodeIfPresent<Int>("scaleMax") ?: 5,
            inverse = c.decodeIfPresent<Boolean>("inverse") ?: false,
            custom = c.decodeIfPresent<Boolean>("custom") ?: false,
            label = c.decodeIfPresent<String>("label"),
            hidden = c.decodeIfPresent<Boolean>("hidden") ?: false,
            archived = c.decodeIfPresent<Boolean>("archived") ?: false,
            usageCount = c.decodeIfPresent<Int>("usageCount"),
        )

        override fun encode(value: MoodTagDTO, c: KeyedEncodingContainer) {
            c.encode(value.key, "key")
            c.encode(value.labelKey, "labelKey")
            c.encodeIfPresent(value.icon, "icon")
            c.encode(value.kind, "kind")
            c.encode(value.scaleMin, "scaleMin")
            c.encode(value.scaleMax, "scaleMax")
            c.encode(value.inverse, "inverse")
            c.encode(value.custom, "custom")
            c.encodeIfPresent(value.label, "label")
            c.encode(value.hidden, "hidden")
            c.encode(value.archived, "archived")
            c.encodeIfPresent(value.usageCount, "usageCount")
        }
    }
}

/** The word of a key the server names. */
object MoodTagCatalogL10n {
    /** The words behind a key, null where this build has none. */
    fun known(key: String): String? =
        // A tag of one's own is no text of the app; this one is gone from the catalogue.
        if (key.startsWith("custom:")) localized("mood.tag.customFallback") else ServerName.catalog(key)

    /** The words behind the key of a tag or factor the person uses, readable where this build has none. */
    fun resolve(key: String): String = known(key) ?: ServerName.readable(key)
}

/** The symbol for each icon name of the server. */
object MoodTagSFSymbol {
    private val table: Map<String, String> = mapOf(
        "smile" to "face.smiling",
        "laugh" to "face.smiling.inverse",
        "meh" to "face.dashed",
        "frown" to "hand.thumbsdown",
        "angry" to "cloud.bolt",
        "heart" to "heart",
        "handheart" to "hands.and.sparkles",
        "partypopper" to "party.popper",
        "thumbsup" to "hand.thumbsup",
        "checkcircle" to "checkmark.circle",
        "alerttriangle" to "exclamationmark.triangle",
        "helpcircle" to "questionmark.circle",
        "swords" to "exclamationmark.bubble",
        "flame" to "flame",
        "zap" to "bolt",
        "star" to "star",
        "gift" to "gift",
        "dumbbell" to "dumbbell",
        "activity" to "waveform.path.ecg",
        "footprints" to "figure.walk",
        "bike" to "bicycle",
        "music" to "music.note",
        "headphones" to "headphones",
        "gamepad2" to "gamecontroller",
        "film" to "film",
        "bookopen" to "book",
        "book" to "book.closed",
        "briefcase" to "briefcase",
        "graduationcap" to "graduationcap",
        "palette" to "paintpalette",
        "camera" to "camera",
        "trees" to "tree",
        "mountain" to "mountain.2",
        "plane" to "airplane",
        "car" to "car",
        "shoppingcart" to "cart",
        "phone" to "phone",
        "users" to "person.2",
        "user" to "person",
        "logout" to "rectangle.portrait.and.arrow.right",
        "banknote" to "banknote",
        "clock" to "clock",
        "slidershorizontal" to "slider.horizontal.3",
        "pill" to "pills",
        "stethoscope" to "stethoscope",
        "syringe" to "syringe",
        "thermometer" to "thermometer.medium",
        "heartpulse" to "heart.text.square",
        "brain" to "brain.head.profile",
        "bath" to "bathtub",
        "bed" to "bed.double",
        "beddouble" to "bed.double",
        "moon" to "moon.zzz",
        "moonstar" to "moon.stars",
        "cigarette" to "smoke",
        "cigaretteoff" to "nosign",
        "baby" to "figure.child",
        "apple" to "fork.knife",
        "pizza" to "fork.knife.circle",
        "utensilscrossed" to "fork.knife",
        "coffee" to "cup.and.saucer",
        "wine" to "wineglass",
        "glasswater" to "drop",
        "candyoff" to "minus.circle",
        "sun" to "sun.max",
        "cloudsun" to "cloud.sun",
        "cloud" to "cloud",
        "cloudrain" to "cloud.rain",
        "cloudmoon" to "cloud.moon",
        "leaf" to "leaf",
        "house" to "house",
        "home" to "house",
        "tag" to "tag",
        "cat" to "cat",
        "dog" to "dog",
        "clockalert" to "clock.badge.exclamationmark",
    )

    /** Where one icon stands for several tags, each tag has its own. */
    private val tagKeyOverrides: Map<String, String> = mapOf(
        "slept_well" to "moon.stars",
        "slept_ok" to "cloud.moon",
        "slept_poorly" to "moon",
        "early_night" to "clock",
        "family" to "house",
        "friends" to "person.2",
        "party" to "figure.dance",
        "alone" to "person",
        "productive" to "checkmark.circle",
        "overtime" to "clock.badge.exclamationmark",
        "day_off" to "figure.walk.departure",
        "travel" to "airplane",
        "sick_day" to "thermometer.medium",
        "walked" to "figure.walk",
    )

    fun symbol(forLucide: String?): String? = if (forLucide.isNullOrEmpty()) null else table[forLucide.lowercase(Locale.ROOT)]

    /** Swift: `symbol(forTag:)`. */
    fun symbolForTag(tag: MoodTagDTO): String = tagKeyOverrides[tag.key] ?: symbol(forLucide = tag.icon) ?: "tag"

    fun symbolForAllowListIcon(name: String): String = symbol(forLucide = name) ?: "tag"
}
