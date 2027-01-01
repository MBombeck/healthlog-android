package dev.healthlog.android.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.DynamicTypeSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLayoutStage
import dev.healthlog.android.designsystem.HLLayoutStage.pair
import dev.healthlog.android.designsystem.HLRowMetrics
import dev.healthlog.android.designsystem.HLScoreRingBand
import dev.healthlog.android.designsystem.HLScoreRingBandLayout
import dev.healthlog.android.designsystem.HLScoreRingLockup
import dev.healthlog.android.designsystem.HLScoreRingTone
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTileRole
import dev.healthlog.android.designsystem.LocalDynamicTypeSize
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.healthScore
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.stage
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.screens.insights.InsightsDerivedCopy
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.math.floor

/** One score of the row, resolved for display. The number and the band are the server's. */
data class TodayScoreTile(
    val id: Score,
    /** The full name, for the screen reader and the page it opens. */
    val name: String,
    /** The name under the ring: the short form of the server where it sends one. No short form lives in the app. */
    val shortName: String,
    /** The number, or the dash of a score that is not from today. */
    val value: String,
    val fraction: Double,
    val tone: HLScoreRingTone,
    /** The score rests on an earlier day: no number, no band, and "not from today" under its name. */
    val isStale: Boolean,
    /** The last value and its day in the words of the server. Spoken, never drawn. */
    val lastValueLine: String?,
    val href: String?,
    /** What is spoken before the word of the band. */
    val spokenBase: String,
    /** The one short line of the server, drawn under the name from the second stage of the grid on. */
    val line: String? = null,
) {
    enum class Score(override val rawValue: String) : RawRepresentable {
        health("health"), sleep("sleep"), readiness("readiness"), recovery("recovery"), medications("medications"), cycle("cycle"),
        ;

        /** Null for the health score with a page of its own, and for the two that open their own pages. */
        val derivedMetric: String?
            get() = when (this) {
                sleep -> "SLEEP_SCORE"
                readiness -> "READINESS"
                recovery -> "RECOVERY_SCORE"
                health, medications, cycle -> null
            }

        val ring: HeroRingID
            get() = when (this) {
                health -> HeroRingID.healthScore
                sleep -> HeroRingID.sleepScore
                readiness -> HeroRingID.readiness
                recovery -> HeroRingID.recovery
                medications -> HeroRingID.medCompliance
                cycle -> HeroRingID.cycle
            }

        companion object {
            /** Swift: `init(_ ring:)`. */
            fun of(ring: HeroRingID): Score = entries.first { it.ring == ring }
        }
    }

    val spokenLabel: String
        get() = spokenLabel(showingLine = false)

    /** Everything the tile says, with the short line where the row draws it. */
    fun spokenLabel(showingLine: Boolean): String =
        HLScoreRingLockup.spokenLabel(spokenBase, tone = tone, isLoad = false, detail = if (showingLine && !isStale) line ?: lastValueLine else lastValueLine)
}

/** Which rings stand, in which order, and what each shows. */
object TodayScoreRowPresentation {
    /**
     * The rings the person chose, as the server resolved them. On a server
     * without the choice the health score, then sleep and readiness; a score
     * the server left out has no ring, nor has one whose module is off.
     */
    fun tiles(
        digest: DailyDigest?,
        morning: DailyMorning?,
        shortLabels: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.dailyScoresShortLabels),
        heroRings: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.dashboardHeroRings),
        isModuleEnabled: (ModuleKey) -> Boolean = { true },
    ): List<TodayScoreTile> {
        // A morning stored before the field keeps the row it had.
        morning?.heroRings?.takeIf { heroRings }?.let { return chosenTiles(it.shownRings, digest, morning.scores, shortLabels) }
        return listOfNotNull(
            digest?.score?.let { health(it, shortLabels) },
            morning?.scores?.sleep?.takeIf { isModuleEnabled(ModuleKey.sleep) }?.let { morningTile(TodayScoreTile.Score.sleep, it, shortLabels) },
            morning?.scores?.readiness?.takeIf { isModuleEnabled(ModuleKey.recovery) }?.let { morningTile(TodayScoreTile.Score.readiness, it, shortLabels) },
        )
    }

    fun name(of: TodayScoreTile.Score): String = when (of) {
        TodayScoreTile.Score.health -> TodayHeroCopy.scoreLabel
        TodayScoreTile.Score.sleep, TodayScoreTile.Score.readiness, TodayScoreTile.Score.recovery -> InsightsDerivedCopy.title(`for` = of.derivedMetric.orEmpty())
        TodayScoreTile.Score.medications -> localized("Medications")
        TodayScoreTile.Score.cycle -> localized("Cycle")
    }

    /** In the order given. A ring whose data did not come has no tile; nothing is filled in. */
    fun chosenTiles(shown: List<HeroRingID>, digest: DailyDigest?, scores: DailyMorning.Scores?, shortLabels: Boolean): List<TodayScoreTile> = shown.mapNotNull { ring ->
        when (ring) {
            HeroRingID.healthScore -> digest?.score?.let { health(it, shortLabels) }
            HeroRingID.sleepScore -> scores?.sleep?.let { morningTile(TodayScoreTile.Score.sleep, it, shortLabels) }
            HeroRingID.readiness -> scores?.readiness?.let { morningTile(TodayScoreTile.Score.readiness, it, shortLabels) }
            HeroRingID.recovery -> scores?.recovery?.let { morningTile(TodayScoreTile.Score.recovery, it, shortLabels) }
            HeroRingID.medCompliance -> scores?.medications?.let { countTile(TodayScoreTile.Score.medications, it, centre = it.line, shortLabels) }
            HeroRingID.cycle -> scores?.cycle?.let { countTile(TodayScoreTile.Score.cycle, it, centre = it.cycle?.day?.toString(), shortLabels) }
        }
    }

    /** A ring whose centre is not its score: the doses of the day ("2/3"), the day of the cycle ("12"). */
    private fun countTile(id: TodayScoreTile.Score, score: DailyMorning.Score, centre: String?, shortLabels: Boolean): TodayScoreTile {
        val tile = morningTile(id, score, shortLabels)
        if (centre == null || tile.isStale) return tile
        // Its line is already what is spoken for the centre.
        return tile.copy(value = centre, lastValueLine = null, spokenBase = "${tile.name}, ${score.line ?: centre}", line = null)
    }

    private fun health(score: DailyDigest.Score, shortLabels: Boolean) = TodayScoreTile(
        id = TodayScoreTile.Score.health,
        name = name(of = TodayScoreTile.Score.health),
        shortName = score.shortLabel.takeIf { shortLabels } ?: name(of = TodayScoreTile.Score.health),
        value = score.value.rounded().toInt().toString(),
        fraction = (score.value / 100).coerceIn(0.0, 1.0),
        tone = TodayHeroScoreRing.ringTone(score),
        isStale = false,
        lastValueLine = null,
        href = null,
        spokenBase = TodayHeroScoreRing.ringAccessibilityBase(score),
    )

    private fun morningTile(id: TodayScoreTile.Score, score: DailyMorning.Score, shortLabels: Boolean): TodayScoreTile {
        val name = name(of = id)
        val tone = TodayMorningPresentation.ringTone(score.ring)
        val isStale = tone == HLScoreRingTone.NotToday
        return TodayScoreTile(
            id = id,
            name = name,
            shortName = score.shortLabel.takeIf { shortLabels } ?: name,
            value = TodayMorningPresentation.ringValueText(score.ring),
            fraction = TodayMorningPresentation.ringFraction(score.ring),
            tone = tone,
            isStale = isStale,
            lastValueLine = score.line.takeIf { isStale },
            href = score.href.ifEmpty { null },
            // The label of the ring adds the band or "not from today" itself.
            spokenBase = score.ring.shownScore?.let { localized("%@ %@ of 100", name, it.toString()) } ?: name,
            line = score.line.takeIf { !isStale },
        )
    }
}

/** How the row stands at a text size. */
object TodayScoreRowLayout {
    /** Three rings to a row. */
    val sharedRingDiameter: Dp = 84.dp
    val ringSpacing: Dp = HLSpace.sm

    /** 84 points, less where the narrowest window does not hold three. Not measured yet, 84. */
    fun ringDiameter(rowWidth: Dp, count: Int): Dp {
        if (rowWidth <= 0.dp || count <= 0) return sharedRingDiameter
        val share = (rowWidth - ringSpacing * (count - 1)) / count
        return minOf(sharedRingDiameter, maxOf(0.dp, floor(share.value).dp))
    }

    /** The narrowest place of a ring when more than three stand in a line. */
    val lineTileMinimum: Dp = HLTileRole.ring.minimumWidth

    sealed interface Arrangement {
        /** Every ring in one line that stands still. */
        data object Fits : Arrangement

        /** One line wider than the card: so many in sight, the rest a pull away. */
        data class Scrolls(val inView: Int, val tileWidth: Dp) : Arrangement
    }

    fun band(count: Int, rowWidth: Dp): HLScoreRingBandLayout.Arrangement = HLScoreRingBandLayout.arrangement(
        width = rowWidth, count = count, minimum = lineTileMinimum, spacing = ringSpacing,
        bleed = HLLayout.cardInset, narrowest = scrollRingDiameter(rowWidth),
    )

    /** Up to three always stand still. From four on they do where each has its place, else the line scrolls; never a second line. */
    fun arrangement(count: Int, rowWidth: Dp): Arrangement =
        band(count, rowWidth).let { if (it.scrolls) Arrangement.Scrolls(it.inView, it.tileWidth) else Arrangement.Fits }

    /** In a line that scrolls the rings are as large as with three. */
    fun scrollRingDiameter(rowWidth: Dp): Dp = ringDiameter(rowWidth, count = 3)

    fun scrollTileWidth(rowWidth: Dp, inView: Int): Dp = maxOf(
        scrollRingDiameter(rowWidth),
        HLScoreRingBandLayout.scrollPlace(width = rowWidth, inView = inView, spacing = ringSpacing, bleed = HLLayout.cardInset),
    )

    /** From the second stage of the grid on the short line of the server stands under the name. */
    fun showsLine(rowWidth: Dp, textSize: DynamicTypeSize): Boolean = HLLayout.stage(rowWidth, textSize) >= HLLayoutStage.pair

    /** The ring beside its name, at the accessibility sizes. */
    val besideRingDiameter: Dp = 72.dp

    /** How far a name under a ring may shrink on its line. */
    const val nameMinimumScale = 0.7f

    enum class Form {
        /** Side by side, each with its name under it. */
        row,

        /** One under the other, the name beside its ring: a third of a phone has no room for a name at the accessibility sizes. */
        lines,
    }

    fun form(textSize: DynamicTypeSize): Form = if (textSize.isAccessibilitySize) Form.lines else Form.row
}

/** The scores of the day in one card, each a door to its page: a ring in the colour of its band with its number and its name, and nothing else on a phone. */
@Composable
fun TodayScoreRow(tiles: List<TodayScoreTile>, onOpen: (TodayScoreTile) -> Unit, modifier: Modifier = Modifier) {
    if (tiles.isEmpty()) return
    val typeSize = LocalDynamicTypeSize.current
    BoxWithConstraints(modifier.fillMaxWidth().testTag("dashboard.scores")) {
        val rowWidth = maxWidth - HLLayout.cardInset * 2
        HLCard {
            when (TodayScoreRowLayout.form(typeSize)) {
                TodayScoreRowLayout.Form.row -> {
                    val diameter = if (TodayScoreRowLayout.band(tiles.size, rowWidth).scrolls) {
                        TodayScoreRowLayout.scrollRingDiameter(rowWidth)
                    } else {
                        TodayScoreRowLayout.ringDiameter(rowWidth, tiles.size)
                    }
                    HLScoreRingBand(
                        tiles, id = { it.id },
                        minimumTileWidth = TodayScoreRowLayout.lineTileMinimum,
                        spacing = TodayScoreRowLayout.ringSpacing,
                        bleed = HLLayout.cardInset,
                        narrowestTile = diameter,
                    ) { tile ->
                        TodayScoreFace(tile, TodayScoreFace.Form.ringOverName, ringDiameter = diameter, showsLine = TodayScoreRowLayout.showsLine(rowWidth, typeSize)) { onOpen(tile) }
                    }
                }
                TodayScoreRowLayout.Form.lines -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                    for (tile in tiles) TodayScoreFace(tile, TodayScoreFace.Form.ringBesideName) { onOpen(tile) }
                }
            }
        }
    }
}

object TodayScoreFace {
    enum class Form { ringOverName, ringBesideName }
}

/** One score: its ring with its name, all of it a button. */
@Composable
fun TodayScoreFace(
    tile: TodayScoreTile,
    form: TodayScoreFace.Form,
    modifier: Modifier = Modifier,
    ringDiameter: Dp = TodayScoreRowLayout.sharedRingDiameter,
    showsLine: Boolean = false,
    onTap: () -> Unit,
) {
    val over = form == TodayScoreFace.Form.ringOverName
    val spoken = tile.spokenLabel(showingLine = showsLine && over)
    val hint = TodayHeroCopy.ringLink(tile.name)
    val scale = if (over) TodayScoreRowLayout.nameMinimumScale else 1f
    val ring = @Composable { diameter: Dp ->
        HLScoreRingLockup(tile.fraction, tile.value, tile.tone, accessibilityLabel = tile.spokenBase, diameter = diameter)
    }
    val staleNote = @Composable {
        // The one line a ring ever gets.
        if (tile.isStale) {
            Text(localizedString("insights.derived.scoreRing.notToday"), HLTextRole.rowStatus, lineLimit = if (over) 1 else null, minimumScaleFactor = scale)
        }
    }
    Button(
        onTap,
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            testTag = "dashboard.scores.${tile.id.rawValue}"
            onClick(label = hint) { onTap(); true }
        },
        style = hlPressable(),
    ) {
        if (over) {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                ring(ringDiameter)
                // A long word becomes a little smaller before it is cut.
                Text(tile.shortName, HLTextRole.rowValue, lineLimit = 1, minimumScaleFactor = scale)
                staleNote()
                if (showsLine && tile.line != null) {
                    Text(tile.line, HLTextRole.footnote, lineLimit = 2, minimumScaleFactor = scale, multilineTextAlignment = TextAlign.Center)
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap), verticalAlignment = Alignment.CenterVertically) {
                ring(TodayScoreRowLayout.besideRingDiameter)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
                    Text(tile.shortName, HLTextRole.rowTitle)
                    staleNote()
                }
            }
        }
    }
}

/** The place of the row while its two reads are on their way: three rings with their names, as high as the row that follows. */
@Composable
fun TodayScoreRowSkeleton(modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { testTag = "dashboard.scores.skeleton" }) {
    val diameter = TodayScoreRowLayout.ringDiameter(maxWidth - HLLayout.cardInset * 2, count = 3)
    HLCard {
        when (TodayScoreRowLayout.form(LocalDynamicTypeSize.current)) {
            TodayScoreRowLayout.Form.row -> Row(horizontalArrangement = Arrangement.spacedBy(TodayScoreRowLayout.ringSpacing)) {
                repeat(3) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                        HLSkeleton(HLSkeleton.Shape.circle, width = diameter)
                        SkeletonName(HLTextRole.rowValue)
                    }
                }
            }
            TodayScoreRowLayout.Form.lines -> Column(verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                repeat(3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(HLLayout.cardGap), verticalAlignment = Alignment.CenterVertically) {
                        HLSkeleton(HLSkeleton.Shape.circle, width = TodayScoreRowLayout.besideRingDiameter)
                        SkeletonName(HLTextRole.rowTitle)
                    }
                }
            }
        }
    }
}

/** A bar in the middle of a line of text, whose height it takes at every text size. */
@Composable
private fun SkeletonName(role: HLTextRole) = Box(contentAlignment = Alignment.Center) {
    Text(" ", role)
    HLSkeleton(HLSkeleton.Shape.capsule, width = 56.dp, height = 12.dp)
}
// inlined: content, face, ring, staleNote, shortLine: inside TodayScoreRow and TodayScoreFace
// omitted: insights_scores_regionlabel: a group has no name of its own for TalkBack, every ring says its score
// omitted: dashboard.scores.notFromToday, dashboard.scores.line: tags of lines that are read with their ring
