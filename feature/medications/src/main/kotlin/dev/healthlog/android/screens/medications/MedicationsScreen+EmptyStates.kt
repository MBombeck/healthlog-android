package dev.healthlog.android.screens.medications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlErrorBannerOverlay
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.util.Task

// MARK: - Deep-link placeholder

object MedicationDeepLinkPlaceholder {
    /**
     * Only once the list has come, without an error, holds something, and the
     * asked medication is still not in it. An error owns the page instead.
     */
    fun isNotFound(isLoading: Boolean, hasError: Boolean, isCatalogEmpty: Boolean, isResolvable: Boolean): Boolean =
        !isLoading && !hasError && !isCatalogEmpty && !isResolvable
}

/**
 * The page of a medication that is not in the list yet: a link opened the app.
 * It loads the list itself and ends in one of three: the page, the error with a
 * way to try again, or the word that there is no such medication.
 */
@Composable
fun MedicationDeepLinkPlaceholder(store: MedicationsStore, requestedID: String) {
    val isNotFound = MedicationDeepLinkPlaceholder.isNotFound(
        isLoading = store.isLoading,
        hasError = store.error != null,
        isCatalogEmpty = store.medications.isEmpty(),
        isResolvable = store.medications.any { it.id == requestedID },
    )
    LaunchedEffect(Unit) { if (store.medications.isEmpty()) store.load() }
    HlErrorBannerOverlay(store.error, retry = { Task { store.load(force = true) } }) {
        Box(Modifier.fillMaxSize().hlScreenBackground(), contentAlignment = Alignment.Center) {
            if (isNotFound) {
                HLEmptyState(
                    icon = "pills.circle",
                    title = localizedString("Medication not found"),
                    modifier = Modifier.testTag("medications.deeplink.notFound"),
                    message = localizedString("medications.deeplink.notFound.reason"),
                )
            } else {
                HLInlineProgress()
            }
        }
    }
}

// MARK: - First-paint skeleton

/** The outline of the page while it loads for the first time: the grid of four weeks, then three rows. */
@Composable
fun MedicationsSkeletonContent() {
    val loading = localizedString("Loading medications")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = loading }, verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLSkeleton(HLSkeleton.Shape.capsule, width = 180.dp, height = 18.dp)
            HLCard {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    repeat(4) {
                        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                            repeat(7) { HLSkeleton(HLSkeleton.Shape.rect, Modifier.weight(1f), height = 28.dp, cornerRadius = 4.dp) }
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLSkeleton(HLSkeleton.Shape.capsule, width = 160.dp, height = 18.dp)
            HLCard {
                Column {
                    repeat(3) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = HLSpace.sm),
                            horizontalArrangement = Arrangement.spacedBy(HLSpace.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HLSkeleton(HLSkeleton.Shape.circle, width = 28.dp, height = 28.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                                HLSkeleton(HLSkeleton.Shape.capsule, width = 140.dp, height = 14.dp)
                                HLSkeleton(HLSkeleton.Shape.capsule, width = 80.dp, height = 12.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
