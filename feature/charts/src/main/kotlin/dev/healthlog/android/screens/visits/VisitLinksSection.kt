package dev.healthlog.android.screens.visits

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLSearchField
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsRowValueText
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.LocalHlSheetStack
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.models.documents.DocumentKind
import dev.healthlog.android.models.shownDose
import dev.healthlog.android.screens.imaging.ImagingDocumentPickerScreen
import dev.healthlog.android.screens.shared.RelatedRecordFormat
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.documentsStore
import dev.healthlog.android.util.LocaleFormats
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** What is filed against a visit: one row a kind, with how many. Nothing is written until the sheet saves. */
@Composable
fun VisitLinksSection(container: AppContainer, families: List<VisitLinkFamily>, draft: () -> VisitDraft, change: (VisitDraft) -> Unit) {
    val stack = LocalHlSheetStack.current
    Section(header = { HLSectionHeader(localizedString("related.title"), rank = HLSectionRank.group) }) {
        for (family in families) {
            val count = family.ids(draft()).size
            val title = localizedString(family.titleKey)
            HLSettingsActionRow(
                title, HLSettingsActionRow.Presents.push, Modifier.testTag("visits.form.links.${family.name}"), trailing = if (count == 0) null else ({ HLSettingsRowValueText(LocaleFormats.current.number(count.toDouble(), 0, 0, Locale.getDefault())) }),
            ) {
                stack?.push(title) {
                    val toggle: (String, Boolean) -> Unit = { id, isOn -> change(family.setting(VisitLinkFamily.toggling(id, isOn, family.ids(draft())), draft())) }
                    if (family == VisitLinkFamily.documents) {
                        ImagingDocumentPickerScreen(container.bodyData.documentsRepo, container.documentsStore, family.ids(draft()).toSet(), DocumentKind.doctorReport) { file, isOn -> toggle(file.id, isOn) }
                    } else {
                        VisitLinkPickerScreen(container, family, family.ids(draft()).toSet(), toggle)
                    }
                }
            }
        }
    }
}

/** Lab results, medications or conditions for a visit: any number is marked. */
@Composable
fun VisitLinkPickerScreen(container: AppContainer, family: VisitLinkFamily, selected: Set<String>, onToggle: (String, Boolean) -> Unit) {
    var options: List<VisitLinkOption>? by remember { mutableStateOf(null) }
    var failed by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val load = suspend {
        failed = false
        try {
            options = VisitLinkOption.load(family, container)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed = options == null
        }
    }
    LaunchedEffect(family) { load() }
    val all = options
    HLForm(Modifier.testTag("visits.link.picker")) {
        if (all != null && all.size > VisitListSearch.threshold) HLSearchField(localizedString("documents.filter.searchPrompt"), query, { query = it })
        when {
            failed -> HLAsyncListErrorRow(load)
            all == null -> HLAsyncListSkeletonRows()
            else -> {
                val shown = VisitLinkOption.matching(query, all)
                if (shown.isEmpty()) {
                    HlStateFreeArea { HLEmptyState(family.record.icon, localizedString(if (all.isEmpty()) "visits.link.empty" else "visits.link.noMatch")) }
                } else {
                    Section {
                        for (option in shown) {
                            key(option.id) {
                                val isOn = option.id in selected
                                HLChoiceRow(option.title, option.detail, Modifier.testTag("visits.link.option"), isSelected = isOn, mode = HLChoiceRow.Mode.multiple) { onToggle(option.id, !isOn) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A search over a list the app holds already, once it is long enough to look for something. */
object VisitListSearch {
    const val threshold = 12

    /** Every word of [query], in any order, with and without its accents. */
    fun matches(query: String, texts: List<String?>): Boolean {
        val text = folded(texts.filterNotNull().joinToString(" "))
        return folded(query).split(" ").filter { it.isNotEmpty() }.all { it in text }
    }

    private fun folded(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT)
    private val marks = Regex("\\p{Mn}+")
}

/** One record a visit can be linked to. */
data class VisitLinkOption(val id: String, val title: String, val detail: String?) {
    companion object {
        fun matching(query: String, options: List<VisitLinkOption>): List<VisitLinkOption> = options.filter { VisitListSearch.matches(query, listOf(it.title, it.detail)) }

        /** The list of the record itself. Lab results newest first. */
        suspend fun load(family: VisitLinkFamily, container: AppContainer): List<VisitLinkOption> = when (family) {
            VisitLinkFamily.documents -> emptyList()
            VisitLinkFamily.labResults -> container.bodyData.labsRepo.labs().results.map { VisitLinkOption(it.id, it.analyte, RelatedRecordFormat.date(it.takenAt, RelatedLink.Kind.labResult)) }
            VisitLinkFamily.medications -> container.medicationsRepo.list().map { VisitLinkOption(it.id, it.name, VisitsPresentation.trimmed(it.shownDose)) }
            VisitLinkFamily.conditions -> container.illnessRepo.episodes().map { VisitLinkOption(it.id, it.label, null) }
        }
    }
}

// inlined: title, symbol: VisitLinkFamily
// inlined: documents_list_title, labs_list_title, t_medications_6b57, t_conditions_97d4: VisitLinkFamily
