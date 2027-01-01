package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.stores.SyncAttention
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.RecentFailure
import dev.healthlog.android.util.RecentFailureLog

// Swift: HLActionBlockGallery, a page of its own. Here its sections are pages of HLBuildingBlockGallery.
// inlined: draft: readings, with the composer
// omitted: launchArgument, HLActionBlockGallery, single, multiple, filterOn, sourceURL: the stepper, the choices, the figure rows and the bar of a page are in the captures of the pages that use them

@Composable
internal fun actionBlocks() {
    var expanded by remember { mutableStateOf(false) }
    HLSectionHeader("Schnellaktionen einer Objektkarte")
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            Text("Lisinopril 5 mg", font = Font.hlHeadline, foregroundStyle = HLText.primary)
            HLTileActions(
                listOf(
                    HLTileActionItem(localizedString("med.card.action.taken"), icon = "checkmark") {},
                    HLTileActionItem(localizedString("med.card.action.skipped"), icon = "forward.end") {},
                ),
                subject = null,
            )
        }
    }
    HLSectionHeader("F4 Textlink: unter der Karte, in der Karte, im Fließtext")
    HLLinkButton("Erweitert", isExpanded = expanded) { expanded = !expanded }
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
            Text("Schlaf und Ruhepuls hängen zusammen.", font = Font.hlBody, foregroundStyle = HLText.primary)
            HLLinkButton("Den Coach fragen", systemImage = "sparkles", alignment = HLLinkButton.Alignment.leading) {}
            Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                Text("Wetterdaten von", font = Font.hlFootnote, foregroundStyle = HLText.secondary)
                HLTextLink("Open-Meteo.com", "https://open-meteo.com", font = Font.hlFootnote)
            }
        }
    }
    HLSectionHeader("Mehr laden: Link und Laden")
    HLLoadMoreRow(hasMore = true, isLoading = false) {}
    HLLoadMoreRow(hasMore = true, isLoading = true) {}
    HLSectionHeader("F5 Symbolknopf")
    HLCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
            HLIconButton("sparkles", "Ask the coach", isLoading = true) {}
            HLIconButton("sparkles", "Ask the coach") {}
            HLIconButton("sparkles", "Ask the coach", isSelected = true) {}
            Text("Puls", Modifier.weight(1f), Font.hlBody, HLText.primary)
            HLIconButton("xmark.circle.fill", "Remove", size = HLIconButtonSize.`inline`) {}
        }
    }
    HLSectionHeader("Chipleiste mit Randblende")
    var chip by remember { mutableStateOf("Puls") }
    HLChipRow {
        for (name in listOf("Übersicht", "Puls", "Blutdruck", "Gewicht", "Schlaf", "Schritte")) {
            HLChip(name, isSelected = chip == name) { chip = name }
        }
    }
}

@Composable
internal fun textsAndFields() {
    var note by remember { mutableStateOf("Kontrolle beim Hausarzt") }
    var segment by remember { mutableStateOf("week") }
    HLSectionHeader("Texte und Felder")
    HLCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            TextEnvironment(foregroundStyle = HLText.primary) { HLWholeWordText("Niedrigdosis-CT der Lunge zur Früherkennung", font = Font.hlHeadline) }
            HLTextField("Titel", note, { note = it }, HLTextField.Kind.text)
            HLTextField("Noch leer", "", {}, HLTextField.Kind.text)
            SegmentedPicker(listOf("week", "last"), segment, { segment = it }, { if (it == "week") "Diese Woche" else "Letzte Woche" })
            HLInlineProgress("Loading")
            HLIconTextRow("bell", "Die Erinnerung kommt zur geplanten Zeit.")
        }
    }
    HLSectionHeader("Quellen und Hinweis")
    HLSourcesLink(MedicalSourceTopic.Metric(MetricKind.bloodPressure))
    HLFormErrorText("Dieser Wert liegt außerhalb des möglichen Bereichs.")
}

@Composable
internal fun banners() {
    // A log of its own with one failure, so the banner has an id to show.
    val failed = remember {
        RecentFailureLog().apply {
            record(RecentFailure(HLClock.now(), "GET", "/api/medications", 500, errorCode = null, requestId = "7f3a91c4-22d1", kind = RecentFailure.Kind.status))
        }
    }
    HLSectionHeader("Fehler über einer Seite")
    ErrorBanner(HLError.Server(500, code = null, message = ""), failureLog = failed, retry = {})
    ErrorBanner(HLError.Offline)
    HLSectionHeader("Laute Erinnerungen")
    CriticalAlarmFailureBanner(listOf("Ramipril", "Metformin")) {}
    HLSectionHeader("Abgeschalteter Bereich")
    FeatureDisabledCard(reason = "Die KI-Auswertung ist auf diesem Server ausgeschaltet.")
    HLSectionHeader("Abgleich")
    val now = HLClock.now()
    SyncStatusCaption(SyncStatusCaption.CaptionState.Preparing, Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.Syncing(pending = 0), Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.Syncing(pending = 3), Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.Queued(count = 2), Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.Transmitted, Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.LastSynced(now.minusSeconds(300)), Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.FailedSince(now.minusSeconds(100_000)), Modifier.padding(top = HLSpace.sm))
    SyncStatusCaption(SyncStatusCaption.CaptionState.Attention(SyncAttention.FailedWrites(2)), Modifier.padding(top = HLSpace.sm))
}

@Composable
internal fun loading() {
    HLSectionHeader("Platzhalter")
    HLCard {
        HLSkeleton(HLSkeleton.Shape.capsule, height = HLSpace.lg)
        HLSkeleton(HLSkeleton.Shape.rect, height = HLSpace.xxxxl)
        HLSkeleton(HLSkeleton.Shape.circle, width = HLSpace.xxxxl, height = HLSpace.xxxxl)
    }
    HLAsyncListSkeletonRows(rowCount = 3)
    HLSectionHeader("Fortschritt")
    HLCard {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.lg), verticalAlignment = Alignment.CenterVertically) {
            for (size in ControlSize.entries) ProgressView(controlSize = size)
        }
    }
}

@Composable
internal fun failed() = HLStateContainer(HLLoadPhase.Error {}, skeleton = {}, empty = {}) {}
