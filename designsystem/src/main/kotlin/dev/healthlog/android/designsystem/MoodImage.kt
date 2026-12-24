package dev.healthlog.android.designsystem

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/** `Image(MoodCopy.iconName(for:))`: the face of a mood from 1 to 5. The words beside it carry the meaning. */
@Composable
fun MoodImage(score: Int, modifier: Modifier = Modifier) = Image(painterResource(moodFaces[score.coerceIn(1, 5) - 1]), contentDescription = null, modifier)

private val moodFaces = listOf(R.drawable.mood1, R.drawable.mood2, R.drawable.mood3, R.drawable.mood4, R.drawable.mood5)
