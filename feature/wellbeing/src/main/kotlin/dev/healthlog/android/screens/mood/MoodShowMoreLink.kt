package dev.healthlog.android.screens.mood

import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLMotion
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString

/** "Show more" and "Show fewer" under a list that shows its first rows. */
@Composable
internal fun MoodShowMoreLink(isExpanded: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    HLLinkButton(localizedString(if (isExpanded) "mood.list.showFewer" else "mood.list.showMore"), modifier, isExpanded = isExpanded) { onChange(!isExpanded) }

/** `withAnimation(HLMotion.spring)`: the card grows and shrinks around the rows that come and go. */
@Composable
internal fun Modifier.expands(): Modifier = animateContentSize(hlAnimation(HLMotion.spring()))
