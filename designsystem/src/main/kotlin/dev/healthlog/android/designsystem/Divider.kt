package dev.healthlog.android.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity

/** `Divider()`: one pixel of the system's separator colour across the width. */
@Composable
fun Divider(modifier: Modifier = Modifier, opacity: Float = 1f) =
    Box(modifier.fillMaxWidth().height(with(LocalDensity.current) { 1.toDp() }).background(SystemColor.separator.opacity(opacity)))
