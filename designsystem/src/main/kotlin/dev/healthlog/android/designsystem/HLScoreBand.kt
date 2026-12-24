package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized

/**
 * The band of a 0 to 100 score, as every score ring colours and speaks it. A
 * ring's colour always means the band; which score it is, its symbol and its
 * name say. The band is the server's, the app sets no thresholds. A load
 * (stress, strain) is banded the other way round by the server, so its [good]
 * is a low load.
 */
enum class HLScoreBand(override val rawValue: String) : RawRepresentable {
    good("good"),
    fair("fair"),
    low("low"),
    ;

    /** The band's word, spoken in a ring's label and painted at no ring: a score reads good, fair, low; a load low, moderate, high. */
    fun word(isLoad: Boolean = false): String = when (this) {
        good -> localized(if (isLoad) "insights.scores.loadBand.green" else "insights.derived.scoreRing.band.green")
        fair -> localized(if (isLoad) "insights.scores.loadBand.yellow" else "insights.derived.scoreRing.band.yellow")
        low -> localized(if (isLoad) "insights.scores.loadBand.red" else "insights.derived.scoreRing.band.red")
    }

    companion object {
        /** The server's token (`green`, `yellow`, `red`, any case). Any other token, or none, is no band. */
        fun of(serverBand: String?): HLScoreBand? = when (serverBand?.lowercase()) {
            "green" -> good
            "yellow" -> fair
            "red" -> low
            else -> null
        }

        /** The band's word in the legend of a score's ranges, the one place it is painted. Null for a band this build does not know. */
        fun legendWord(serverBand: String?, isLoad: Boolean = false): String? = of(serverBand)?.word(isLoad)
    }
}

/** What a score ring shows. */
sealed interface HLScoreRingTone {
    /** A score with a band: the arc in the band's colour. */
    data class Band(override val band: HLScoreBand) : HLScoreRingTone

    /** A score without a band: the arc in the neutral ink. */
    data object Neutral : HLScoreRingTone

    /** A score that rests on an earlier day: the track alone and a dash. Spoken, "not from today" stands where the band's word would. */
    data object NotToday : HLScoreRingTone

    /** No score at all: the track alone with the dash. */
    data object Empty : HLScoreRingTone

    /** The band, when the ring carries one. */
    val band: HLScoreBand? get() = null

    /** `true` for a ring that draws its track and no arc, with the dash in place of a number. */
    val showsTrackOnly: Boolean get() = this == NotToday || this == Empty

    /** The word spoken after the ring's label. */
    fun spokenWord(isLoad: Boolean = false): String? = when (this) {
        is Band -> band.word(isLoad)
        NotToday -> localized("insights.derived.scoreRing.notToday")
        Neutral, Empty -> null
    }

    companion object {
        /** What stands in the centre of a ring that shows its track alone. */
        const val trackOnlyMark = "—"

        /** Empty without a value, the track alone for a value that is not about today, the band's where the server sent one, neutral otherwise. */
        fun resolve(serverBand: String?, hasValue: Boolean, isFromToday: Boolean = true): HLScoreRingTone = when {
            !hasValue -> Empty
            !isFromToday -> NotToday
            else -> HLScoreBand.of(serverBand)?.let(::Band) ?: Neutral
        }
    }
}

/**
 * The colours of the score rings, light and dark: the calm scale tuned for
 * red-green colour blindness that the web uses. The two sides share these
 * values; change them only together.
 */
object HLScoreBandPalette {
    /** One token as sRGB hex, light and dark. */
    data class Token(val light: Int, val dark: Int) {
        val color: Color get() = Color(hex = if (HLAppearance.colorScheme == ColorScheme.dark) dark else light)
    }

    val good = Token(light = 0x0B7F5C, dark = 0x3CC291)
    val fair = Token(light = 0xB9770A, dark = 0xECB354)
    val low = Token(light = 0xB23A32, dark = 0xDC5F58)

    /** The arc of a score without a band. */
    val ink = Token(light = 0x4B4658, dark = 0xC9CDD8)

    /** The unfilled track of every score ring. */
    val track = Token(light = 0xDAD8DE, dark = 0x44475A)

    fun token(band: HLScoreBand): Token = when (band) {
        HLScoreBand.good -> good
        HLScoreBand.fair -> fair
        HLScoreBand.low -> low
    }

    /** The token of a ring's arc. A ring that shows its track alone draws none; it reads the ink so a caller never has to branch. */
    fun arcToken(tone: HLScoreRingTone): Token = tone.band?.let(::token) ?: ink

    fun arc(tone: HLScoreRingTone): Color = arcToken(tone).color

    /** The fair band as text in the light appearance: the arc's amber reads at 3.5 to 1, enough for a ring and not for a number. */
    val fairText = Token(light = 0x946006, dark = fair.dark)

    /** The token a number of a score part is written in, readable as text on the card in both appearances. */
    fun textToken(band: HLScoreBand): Token = if (band == HLScoreBand.fair) fairText else token(band)
}

/** `.hlScoreBand(_:)`: a score number in the colour of the server's band; without one it keeps the [ink] of its row. Only the number takes it. */
fun hlScoreBand(band: HLScoreBand?, ink: Color): Color = band?.let { HLScoreBandPalette.textToken(it).color } ?: ink

// omitted: scoreHex: Color(hex =) of HLAppearance.kt
