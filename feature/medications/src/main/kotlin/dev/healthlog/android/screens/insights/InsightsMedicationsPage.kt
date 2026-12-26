package dev.healthlog.android.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLComplianceBar
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLPressableButtonStyle
import dev.healthlog.android.designsystem.HLRadius
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSkeleton
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLStateContainer
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlPressable
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.screens.coach.CoachLaunch
import dev.healthlog.android.screens.medications.ComplianceHeatmapSection
import dev.healthlog.android.screens.medications.MedicationCard
import dev.healthlog.android.services.ai.CoachLaunchScope
import dev.healthlog.android.services.ai.CoachScopeSource
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.activeMedications
import dev.healthlog.android.stores.cardComplianceSnapshot
import dev.healthlog.android.util.localized
import java.util.Locale

/** The adherence of the medications: one card each, then all of them over the weeks. */
@Composable
fun InsightsMedicationsPage(
    container: AppContainer,
    onOpen: (Medication) -> Unit,
    /** The tab that adds one. */
    onAdd: () -> Unit,
    info: HLInfoContent,
    /** The cloud of adherence and blood pressure, null while the server has none. */
    correlation: (@Composable () -> Unit)? = null,
    /** Null while the coach is held back. */
    onAskCoach: ((CoachLaunch) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    val store = container.medicationsStore
    val head = @Composable {
        HLTabHeader(
            localizedString("Medications"), titleIdentifier = "insights.page.header.title.medications",
            actions = HLTabHeaderActions(
                listOfNotNull(
                    HLTabHeaderAction.info(info, identifier = "insights.medications.info"),
                    onAskCoach?.let { ask -> HLTabHeaderAction.coach("insights.medications.coach") { ask(CoachLaunch(scope = CoachLaunchScope(CoachScopeSource.compliance))) } },
                ),
            ),
        )
    }
    InsightsPageHead(onBack, head) {
        HlPullToRefresh({ store.load() }) {
            HLPage {
                if (!insightsInPager) head()
                val medications = store.activeMedications
                HLStateContainer(InsightsMedicationsPage.phase(store), skeleton = { HLSkeleton(HLSkeleton.Shape.rect, Modifier.fillMaxWidth(), height = 120.dp, cornerRadius = HLRadius.card) }, empty = { EmptyState(onAdd) }) {
                    for (medication in medications) MedicationAdherenceCard(medication, store) { onOpen(medication) }
                    if (ComplianceHeatmapSection.isShown(store.compliance)) HLCard { ComplianceHeatmapSection(store.compliance, container.settingsStore.complianceHeatmapWeeks) }
                    if (correlation != null) {
                        HLSectionHeader(localizedString("Relationships"), rank = HLSectionRank.area)
                        correlation()
                    }
                    HLSyncStatusFooter(screenLoading = store.isLoading)
                }
            }
        }
    }
}

object InsightsMedicationsPage {
    /** On iOS an empty list is an answer. Here it is one only once the server gave it. */
    fun phase(store: MedicationsStore): HLLoadPhase = when {
        store.activeMedications.isNotEmpty() -> HLLoadPhase.Loaded
        store.hasLoadedMedications -> HLLoadPhase.Empty
        store.error != null -> HLLoadPhase.Error { store.load() }
        else -> HLLoadPhase.Loading
    }

    /** What it is for, and that it is taken only when needed: then there is no adherence below. */
    fun categoryLine(medication: Medication, isAsNeeded: Boolean): String? {
        val category = MedicationCard.categoryPillLabel(category = medication.category, label = medication.categoryLabel)
        if (!isAsNeeded) return category
        val asNeeded = localized("insights.compliance.asNeeded")
        return if (category == null) asNeeded.replaceFirstChar { it.titlecase(Locale.getDefault()) } else "$category, $asNeeded"
    }
}

/** The whole card opens the medication. */
@Composable
private fun MedicationAdherenceCard(medication: Medication, store: MedicationsStore, onOpen: () -> Unit) {
    val snapshot = store.cardComplianceSnapshot(`for` = medication)
    val hint = localizedString("medications.row.detail_hint")
    Button(
        onOpen, Modifier.testTag("insights.medications.card.${medication.id}").semantics { onClick(hint) { onOpen(); true } },
        style = hlPressable(hover = HLPressableButtonStyle.Hover.lift),
    ) {
        HLCard {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                    Text("${medication.name} ${medication.shownDose}", HLTextRole.objectName)
                    InsightsMedicationsPage.categoryLine(medication, isAsNeeded = snapshot != null && !snapshot.serverUnavailable && snapshot.displayRows.isEmpty())?.let {
                        Text(it, HLTextRole.tileLabel)
                    }
                }
                if (snapshot == null) {
                    for (days in listOf(7, 30)) HLComplianceBar(localizedString("med.card.compliance.window.label", days), rate = null)
                } else {
                    for (row in snapshot.displayRows) HLComplianceBar(localizedString("med.card.compliance.window.label", row.days), row.rate)
                    if (snapshot.serverUnavailable) Text(localizedString("med.compliance.unavailable"), HLTextRole.footnote)
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onAdd: () -> Unit) = HLEmptyState("pills", localizedString("No medications yet"), Modifier.testTag("insights.medications.empty")) {
    HLButton(localizedString("Add medication"), Modifier.testTag("insights.medications.empty.add"), systemImage = "plus", variant = HLButton.Variant.secondary, action = onAdd)
}

// inlined: headerActions, pageHeader, content, medicationCard, emptyState, correlationBlock: the parts above
// inlined: medicationDetailDestination, medicationCorrelationPanel: the shell opens the medication and hands over the panel, see InsightsDestinations.kt in :app
// inlined: coachLaunch, coachVisible, AskCoachSheet: the shell has the one sheet of the coach
// omitted: coachZoom: a sheet comes from below
// inlined: MedicationDetailScreen, CorrelationsPanel: the app opens the one and hands in the other
// omitted: hlBeside: a wide window; the phone has one column
// omitted: hlZoomTransition: pages are pushed as everywhere on Android
// omitted: med_compliance_loading: the rows keep their place without a word
