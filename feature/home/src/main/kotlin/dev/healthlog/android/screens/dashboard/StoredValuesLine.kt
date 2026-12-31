package dev.healthlog.android.screens.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.healthlog.android.screens.charts.StoredStateLine
import dev.healthlog.android.stores.DashboardStore
import dev.healthlog.android.stores.storedAgeCaption
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** Since when the tiles under it stand. A server that answers replaces them within a moment, so the line waits that long and the page does not jump. */
@Composable
fun StoredValuesLine(store: DashboardStore, isOnline: Boolean) {
    val age = store.storedAgeCaption() ?: return
    var hasWaited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(2.seconds)
        hasWaited = true
    }
    if (hasWaited || !isOnline) StoredStateLine(age)
}
