package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign

object HLStepperHeader {
    enum class Direction {
        previous,
        next,
        ;

        val systemImage: String
            get() = when (this) {
                previous -> "chevron.left"
                next -> "chevron.right"
            }
    }
}

/** Back and forth through days, weeks or months: the title in the middle, one arrow on each side. */
@Composable
fun HLStepperHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    previousLabel: String = localizedString("hl.stepper.previous"),
    nextLabel: String = localizedString("hl.stepper.next"),
    canGoPrevious: Boolean = true,
    canGoNext: Boolean = true,
    identifier: String? = null,
    previous: () -> Unit,
    next: () -> Unit,
) {
    @Composable
    fun Chevron(direction: HLStepperHeader.Direction) {
        val back = direction == HLStepperHeader.Direction.previous
        HLIconButton(
            direction.systemImage,
            if (back) previousLabel else nextLabel,
            Modifier.hlOptionalIdentifier(identifier?.let { "$it.${direction.name}" }),
            enabled = if (back) canGoPrevious else canGoNext,
            action = if (back) previous else next,
        )
    }
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
        Chevron(HLStepperHeader.Direction.previous)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(HLSpace.xxs), Alignment.CenterHorizontally) {
            TextEnvironment(foregroundStyle = HLText.primary) { HLWholeWordText(title, Modifier.fillMaxWidth(), Font.hlHeadline, Alignment.CenterHorizontally) }
            if (subtitle != null) Text(subtitle, HLTextRole.note, multilineTextAlignment = TextAlign.Center)
        }
        Chevron(HLStepperHeader.Direction.next)
    }
}
// omitted: verbatim, titleWords: every title here is a text
