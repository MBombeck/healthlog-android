package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.models.HealthScoreBand

object HLScoreRingLockup {
    /** The ring of a tile and of the start page. */
    val tileDiameter: Dp = 96.dp

    /** The ring at the head of every score page. */
    val pageDiameter: Dp = 64.dp

    /**
     * The spoken label with the band word after it ("Readiness 84 of 100,
     * good"), then the detail as a sentence of its own. A score that is not
     * about today takes "not from today" in the word's place. A neutral ring
     * and one without any score take no word.
     */
    fun spokenLabel(label: String, tone: HLScoreRingTone, isLoad: Boolean, detail: String? = null): String {
        val word = tone.spokenWord(isLoad)
        val spoken = if (word != null) "$label, $word" else label
        return if (detail.isNullOrEmpty()) spoken else "$spoken. $detail"
    }
}

/**
 * A score ring as a screen shows it: the ring in the band's colour with the
 * number in its centre, and nothing under or beside it that words the band. The
 * word is spoken and painted nowhere. Every score ring of a screen goes through
 * here; only a row-sized ring of a score's parts uses [HLScoreRing] itself.
 *
 * @param unit a line under the value, for a ring that is no 0 to 100 score
 * @param isLoad stress, strain: the spoken word reads low to high
 * @param accessibilityLabel the ring's statement without the band word
 * @param accessibilityDetail what is read after the band word, already punctuated between its parts
 */
@Composable
fun HLScoreRingLockup(
    fraction: Double,
    value: String?,
    tone: HLScoreRingTone,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    isLoad: Boolean = false,
    diameter: Dp = HLScoreRingLockup.tileDiameter,
    accessibilityDetail: String? = null,
) = HLScoreRing(
    fraction, diameter, modifier, value, label = unit, tone = tone,
    accessibilityLabel = HLScoreRingLockup.spokenLabel(accessibilityLabel, tone, isLoad, accessibilityDetail),
)

/** The tone of the health score's ring: the band of the number where the server sent one. */
fun HLScoreRingTone.Companion.healthScore(band: HealthScoreBand?): HLScoreRingTone = resolve(serverBand = band?.rawValue, hasValue = true)
