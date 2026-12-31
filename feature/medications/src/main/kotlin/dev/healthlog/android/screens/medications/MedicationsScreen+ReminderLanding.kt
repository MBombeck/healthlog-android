package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.ScrollViewProxy
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.swiftUISmooth
import dev.healthlog.android.stores.AppRouter
import dev.healthlog.android.stores.MedicationReminderLanding
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.consumeMedicationLanding
import kotlinx.coroutines.delay

/**
 * Takes what the router has parked and lets the mark go after a moment. The
 * clock starts once the medications are there, so a cold start from the
 * reminder still shows it.
 */
@Composable
fun MedicationLandingConsumer(router: AppRouter, store: MedicationsStore, landing: MedicationReminderLanding?, onLanding: (MedicationReminderLanding?) -> Unit) {
    LaunchedEffect(router.pendingMedicationLanding) {
        if (router.pendingMedicationLanding != null) onLanding(router.consumeMedicationLanding())
    }
    LaunchedEffect(landing?.sequence, store.hasLoadedMedications) {
        if (landing == null || !store.hasLoadedMedications) return@LaunchedEffect
        delay(MedicationReminderLanding.markDuration.toMillis())
        onLanding(null)
    }
}

/** Scrolls to the topmost marked card. A second tap on the same reminder scrolls again. */
@Composable
fun MedicationLandingScroll(scroll: ScrollViewProxy, cardID: String?, sequence: Int?) {
    // Read when it scrolls: below a banner that comes in, the inset is another one in every frame.
    val insets = LocalSafeAreaInsets.current
    val density = LocalDensity.current
    val animation = hlAnimation<Float>(swiftUISmooth())
    LaunchedEffect(cardID, sequence) {
        if (cardID != null) scroll.scrollTo(cardID, ScrollViewProxy.Anchor.center, with(density) { insets.calculateTopPadding().toPx() }, animation)
    }
}
