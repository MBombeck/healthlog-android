package dev.healthlog.android.screens.personalrecords

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLHaptic
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.LocalAccessibilityReduceMotion
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlBounces
import dev.healthlog.android.designsystem.hlGlassBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.PersonalRecordDTO
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** A new record over the whole screen: confetti, its name and its value. It goes by itself, or with a tap. */
@Composable
fun CelebrationOverlay(record: PersonalRecord, units: UnitPreferences, onDismiss: () -> Unit) {
    val reduceMotion = LocalAccessibilityReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(record.id) {
        haptics.performHapticFeedback(HLHaptic.success)
        repeat(2) {
            delay(80.milliseconds)
            haptics.performHapticFeedback(HLHaptic.lift)
        }
        delay(2340.milliseconds)
        dismiss()
    }
    val spoken = CelebrationOverlay.spokenAchievement(record.base, units)
    Box(
        Modifier
            .fillMaxSize()
            .testTag("records.celebration")
            .clearAndSetSemantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Assertive
                onClick { dismiss(); true }
            }
            .pointerInput(Unit) { detectTapGestures { dismiss() } }
            .background(HLColor.inkScrim.opacity(0.45)),
        Alignment.Center,
    ) {
        if (!reduceMotion) Confetti(record.id)
        // White on the iPhone, whose glass goes dark over the dimmed page. Ours stays light in light mode.
        val ink = HLText.primary
        Column(
            Modifier.padding(HLSpace.lg).hlGlassBackground(HLRadius.sheet, fallback = HLSurface.secondary).padding(HLSpace.xl),
            Arrangement.spacedBy(HLSpace.sm),
            Alignment.CenterHorizontally,
        ) {
            Image("rosette", Modifier.hlBounces(), Font.system(64.dp, Font.Weight.bold))
            Text(localizedString("New record!"), font = Font.hlTitle1, foregroundStyle = ink)
            Text(MetricTypeLocalisation.label(forType = record.base.metricType), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = ink.opacity(0.9), multilineTextAlignment = TextAlign.Center)
            Text(CelebrationOverlay.valueText(record.base, units), font = Font.hlTitle3.monospacedDigit(), foregroundStyle = ink, multilineTextAlignment = TextAlign.Center)
        }
    }
}

object CelebrationOverlay {
    /** A whole number without a decimal, every other with one. */
    fun valueText(`for`: PersonalRecordDTO, units: UnitPreferences = UnitPreferences.standard): String {
        val value = `for`.displayValue(units)
        if (!value.isFinite()) return HLValueFormat.placeholder
        val number = HLNumberFormat.decimal(value, fractionDigits = if (value == value.rounded()) 0 else 1)
        val unit = `for`.displayUnit(units).trim()
        return if (unit.isEmpty()) number else "$number $unit"
    }

    fun spokenAchievement(`for`: PersonalRecordDTO, units: UnitPreferences = UnitPreferences.standard): String =
        localized("New personal record: %@, %@", MetricTypeLocalisation.label(forType = `for`.metricType), valueText(`for`, units))
}

/** Every piece leaves the middle, falls and fades. The frames end with the last of them. */
@Composable
private fun Confetti(recordID: String) {
    val ink = HLText.primary
    val good = HLColor.statusOK
    val particles = remember(recordID, ink, good) { Particle.seed(count = 60, tints = listOf(ink, ink, ink.copy(alpha = 0.7f), ink.copy(alpha = 0.4f), good, good.copy(alpha = 0.6f))) }
    var elapsed by remember(recordID) { mutableFloatStateOf(0f) }
    LaunchedEffect(recordID) {
        val last = particles.maxOf { it.lifespan }
        val start = withFrameNanos { it }
        while (elapsed <= last) elapsed = withFrameNanos { (it - start) / 1e9f }
    }
    Canvas(Modifier.fillMaxSize()) {
        for (particle in particles) {
            val progress = elapsed / particle.lifespan
            if (progress >= 1) continue
            drawCircle(particle.tint, 4.dp.toPx(), particle.position(elapsed, size), alpha = 1 - progress)
        }
    }
}

/** One piece of confetti, in parts of the screen and of the screen per second. */
internal data class Particle(val id: Int, val origin: Offset, val velocity: Offset, val tint: Color, val lifespan: Float) {
    fun position(elapsed: Float, size: Size): Offset =
        Offset((origin.x + velocity.x * elapsed) * size.width, (origin.y + velocity.y * elapsed + 0.5f * 9.8f * elapsed * elapsed) * size.height)

    companion object {
        fun seed(count: Int, tints: List<Color>, random: Random = Random.Default): List<Particle> = List(count) { index ->
            Particle(
                id = index,
                origin = Offset(0.5f, 0.5f),
                velocity = Offset(-0.35f + 0.7f * random.nextFloat(), -0.6f + 0.4f * random.nextFloat()),
                tint = tints.random(random),
                lifespan = 0.7f + 0.9f * random.nextFloat(),
            )
        }
    }
}

// inlined: confettiCanvas, maxParticleLifespan, burstFinished, start, celebrate, celebrationTask, successTick, heavyTick, t, announcement: in the overlay and in Confetti
// inlined: symbolEffect: hlBounces
// omitted: snappy 0.18: turns the bounce on; here it begins with the overlay
// inlined: size 8: a radius of 4 dp in Confetti
