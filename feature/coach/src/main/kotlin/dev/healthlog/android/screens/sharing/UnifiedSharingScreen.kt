package dev.healthlog.android.screens.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.screens.settings.StepUpConfirmation
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.stores.ReportSelectionStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.SharingRoute
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.stores.canProduce
import dev.healthlog.android.stores.chooseLookBack
import dev.healthlog.android.stores.offerVisitQuestions
import dev.healthlog.android.stores.offersVisitQuestions
import dev.healthlog.android.stores.presetWindow
import dev.healthlog.android.stores.produce
import dev.healthlog.android.stores.takeReportVisits
import dev.healthlog.android.stores.visitQuestionsEncounterID
import dev.healthlog.android.stores.windowInterval
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * The one page that hands the record over: what goes along, for which days, and
 * last of all in which form. A link, a PDF, a package and a FHIR file are the
 * four answers to that last question. Everything it asks and says stands on the
 * page itself.
 */
@Composable
fun UnifiedSharingScreen(container: AppContainer, route: SharingRoute = SharingRoute(), onBack: () -> Unit) {
    val overview = container.overview
    val store = rememberPageStore("sharing") { overview.makeUnifiedSharingStore(form = route.form).apply { presetWindow(route.window) } }
    val linkStore = rememberPageStore("sharing.link") { overview.makeShareLinkStore() }
    val practice = rememberPageStore("sharing.practice") { overview.makeReportPracticeNameStore() }
    val produce: suspend () -> Unit = {
        store.produce(overview.outputContext(locale = store.reportLanguage.rawValue, isBackendReachable = container.backendAvailability.isReachable, linkStore = linkStore))
    }
    LaunchedEffect(store) {
        practice.loadPrefill()
        if (practice.didPrefill && store.practiceName.isEmpty()) store.practiceName = practice.draft
    }
    LaunchedEffect(store) {
        val isFirstRead = store.phase == ReportSelectionStore.Phase.Idle
        store.load()
        if (!isFirstRead || !store.offersVisitQuestions) return@LaunchedEffect
        route.visit?.takeIf { it.hasOpenQuestions }?.let { store.offerVisitQuestions(of = it) }
        tryOrNull { container.bodyData.encountersRepo.upcoming() }?.let { store.takeReportVisits(it.upcoming) }
    }
    HLNavigationPage(onBack, title = localizedString("sharing.unified.title")) {
        HLPage {
            HLCard(localizedString("sharing.unified.what.title")) {
                UnifiedSharingSelectionSection(store)
                VisitRow(store)
            }
            PeriodCard(store)
            FormCard(store)
            when (store.outputForm) {
                UnifiedSharingStore.OutputForm.link -> LinkCards(store)
                UnifiedSharingStore.OutputForm.pdf -> {
                    HLCard(localizedString("doctorReport.practice.title"), subtitle = localizedString("doctorReport.practice.subtitle")) {
                        TextField(
                            localizedString("doctorReport.practice.placeholder"), practice.draft,
                            {
                                practice.setDraftFromUser(it)
                                store.practiceName = it
                            },
                            Modifier.testTag("sharing.unified.practiceName"),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
                        )
                    }
                    UnifiedSharingReportLanguageSection(store)
                }
                UnifiedSharingStore.OutputForm.zip -> HLCard(layout = HLCardLayout.rows) {
                    HLSettingsToggleRow(localizedString("Include charts"), null, store.includeCharts, { store.includeCharts = it }, accessibilityID = "sharing.unified.includeCharts")
                }
                // Nothing more to ask.
                UnifiedSharingStore.OutputForm.fhir, null -> Unit
            }
            ActionCard(store, produce) { UnifiedSharingResultSection(store, linkStore, container.configuredServer.baseURL?.toString()) }
            ManageCard()
            HealthExportDisclaimerCard()
        }
    }
    // A link the server wants a fresh proof for: confirmed, it is made with that.
    StepUpConfirmation(container, linkStore.stepUp, onConfirmed = produce)
}

object UnifiedSharingScreen {
    /** The first moment of the day that many days ago, until now. */
    fun lookBack(days: Int, now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): ReportWindow.Interval =
        ReportWindow.Interval(now.atZone(zone).toLocalDate().minusDays(days.toLong()).atStartOfDay(zone).toInstant(), now)

    /** First and last day of the span. Its end is not part of it, so the last day is the one before. */
    fun periodLine(interval: ReportWindow.Interval?): String? {
        if (interval == null || interval.end <= interval.start) return null
        return localized("sharing.unified.period.window %@ %@", HLDateFormat.date(interval.start), HLDateFormat.date(interval.end.minusMillis(1)))
    }

    /** What the server takes: tomorrow at the earliest, 90 days at the most. */
    fun expiryRange(now: Instant = HLClock.now(), zone: ZoneId = HLClock.zone()): ClosedRange<Instant> {
        val today = now.atZone(zone)
        return today.plusDays(1).toInstant()..today.plusDays(UnifiedSharingStore.maxExpiryDays.toLong()).toInstant()
    }
}

/** Which visit the questions are for, while they are ticked: two visits are two doctors. */
@Composable
private fun VisitRow(store: UnifiedSharingStore) {
    val chosen = store.visitQuestionsEncounterID ?: return
    HLFormPicker(
        localizedString("related.kind.encounter"), chosen, { store.reportVisitID = it }, store.reportVisits.map { it.id }, Modifier.testTag("sharing.unified.visit"),
    ) { id -> UnifiedSharingCopy.visitTitle(store.reportVisits.firstOrNull { it.id == id }) }
}

@Composable
private fun PeriodCard(store: UnifiedSharingStore) = HLCard(localizedString("sharing.unified.period.title")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        UnifiedSharingScreen.periodLine(store.windowInterval ?: UnifiedSharingScreen.lookBack(store.periodDays))?.let {
            Text(it, Modifier.testTag("sharing.unified.period.window"), Font.hlSubhead, HLText.primary)
        }
        // With the days of a visit none of the look-backs is chosen; a tap on one ends them.
        HLAdaptiveSegmentedPicker(
            localizedString("sharing.unified.period.title"), UnifiedSharingStore.periodOptions, if (store.window == null) store.periodDays else null,
            { days -> if (days != null) store.chooseLookBack(days) }, { days -> days?.let(UnifiedSharingCopy::periodLabel).orEmpty() }, Modifier.testTag("sharing.unified.period"),
        )
    }
}

/** One line for each form, and what the chosen one is in full below, where a sentence can wrap. */
@Composable
private fun FormCard(store: UnifiedSharingStore) = HLCard(localizedString("sharing.unified.form.title")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Column(verticalArrangement = Arrangement.spacedBy(HLLayout.rowSpacing)) {
            for (form in UnifiedSharingStore.OutputForm.entries) {
                HLChoiceRow(
                    UnifiedSharingCopy.formTitle(form), modifier = Modifier.testTag("sharing.unified.form.${form.rawValue}"), symbol = UnifiedSharingCopy.formSymbol(form),
                    isSelected = store.outputForm == form, mode = HLChoiceRow.Mode.singleOpen, wraps = true,
                ) { store.setOutputForm(form) }
            }
        }
        store.outputForm?.let { Text(UnifiedSharingCopy.formBody(it), HLTextRole.note, Modifier.testTag("sharing.unified.form.body")) }
    }
}

@Composable
private fun LinkCards(store: UnifiedSharingStore) {
    HLCard(localizedString("Label")) {
        TextField(localizedString("e.g. Dr. Schmidt — cardiology"), store.linkLabel, { store.linkLabel = it }, Modifier.testTag("sharing.unified.link.label"))
    }
    HLCard {
        val range = UnifiedSharingScreen.expiryRange()
        DatePicker(
            store.expiresAt ?: range.start, { store.expiresAt = it }, Modifier.testTag("sharing.unified.expiry"), setOf(DatePickerComponent.date),
            earliest = range.start, latest = range.endInclusive,
        ) { HLRowTitle(localizedString("Expires")) }
    }
}

@Composable
private fun ActionCard(store: UnifiedSharingStore, produce: suspend () -> Unit, result: @Composable () -> Unit) = HLCard(localizedString("sharing.unified.action.title")) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
        val isWorking = store.outcome == UnifiedSharingStore.Outcome.Working
        // What an empty choice means, next to the button that acts on it.
        if (store.needsSectionChoice) {
            Text(localizedString("sharing.unified.emptySelection.pickSection"), HLTextRole.note, Modifier.testTag("sharing.unified.emptySelection.pickSection"))
        } else if (store.isDocumentsOnly) {
            Caption(localizedString("sharing.unified.emptyMeaning"), Modifier.testTag("sharing.unified.emptyMeaning"))
        }
        HLButton(
            UnifiedSharingCopy.actionTitle(store.outputForm), Modifier.testTag("sharing.unified.produce"), systemImage = "paperplane.fill",
            isLoading = isWorking, enabled = store.canProduce && !isWorking,
        ) { Task { produce() } }
        // A grey button says why it is grey.
        if (store.outputForm == null) Caption(localizedString("sharing.unified.produce.needsForm"), Modifier.testTag("sharing.unified.produce.needsForm"))
        result()
    }
}

/** What was already shared. */
@Composable
private fun ManageCard() {
    val path = LocalNavigationPath.current
    HLCard(layout = HLCardLayout.rows) {
        HLSettingsActionRow(localizedString("Active links"), HLSettingsActionRow.Presents.push, Modifier.testTag("sharing.unified.manageLinks")) { path?.add(SettingsRoute.shareLinks) }
    }
}

/** From `HealthExportDisclaimerCard.swift`: that this is no document of a doctor, where the document leaves the app. */
@Composable
private fun HealthExportDisclaimerCard() {
    val path = LocalNavigationPath.current
    HLCard(localizedString("appstore.disclaimer.card_title"), Modifier.testTag("healthExport.disclaimer")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Caption(localizedString("export.disclaimer.not_certified"))
            HLSettingsActionRow(localizedString("settings.about.medicalSources"), HLSettingsActionRow.Presents.push, Modifier.testTag("export.disclaimer.sourcesLink")) {
                path?.add(MoreRoute.medicalSources)
            }
        }
    }
}

// inlined: loadVisits, whatCard, formRow, formDetailCard, practiceCard, chartsCard, expiryCard, linkDetailCard, produce: the parts above
// omitted: makeSnapshot, appVersion: the server makes every form; the report made on the phone needs what only iOS keeps there
// inlined: preselectedForm: the route
// omitted: HLBlockLoading: the store is there before the page
// inlined: ShareWithClinicianScreen: SettingsRoute
// inlined: font hlFootnote 0 of 1, font hlCaption 0 of 2: Caption and HLTextRole.note
