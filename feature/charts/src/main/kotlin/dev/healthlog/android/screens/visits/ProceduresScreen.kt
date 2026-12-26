package dev.healthlog.android.screens.visits

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAsyncListErrorRow
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLazyBlock
import dev.healthlog.android.designsystem.HLLazyPage
import dev.healthlog.android.designsystem.HLLoadPhase
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.HlStateFreeArea
import dev.healthlog.android.designsystem.hlSection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.year
import dev.healthlog.android.models.Visit
import dev.healthlog.android.stores.VisitsStore
import dev.healthlog.android.util.HLClock
import java.time.ZoneId

data object ProceduresRoute

/** The procedures and operations a person had, newest first, one group a year. Read-only: a procedure is a visit of that kind. */
@Composable
fun ProceduresScreen(store: VisitsStore, onBack: () -> Unit, open: (Any) -> Unit) {
    var hasFailed by remember { mutableStateOf(false) }
    var hasLoaded by remember { mutableStateOf(false) }
    val load = suspend {
        val read = store.loadProcedures()
        hasFailed = !read
        hasLoaded = hasLoaded || read
    }
    LaunchedEffect(store) { load() }
    val phase = when {
        store.procedures.isNotEmpty() -> HLLoadPhase.Loaded
        hasFailed -> HLLoadPhase.Error(load)
        hasLoaded -> HLLoadPhase.Empty
        else -> HLLoadPhase.Loading
    }
    HLNavigationPage(onBack, Modifier.testTag("visits.procedures"), title = localizedString("visits.procedures.title")) {
        HlPullToRefresh(action = load) {
            HLLazyPage {
                when (phase) {
                    HLLoadPhase.Loading -> item(key = "loading") { HLLazyBlock { HLAsyncListSkeletonRows() } }
                    is HLLoadPhase.Error -> item(key = "error") { HLLazyBlock { HLAsyncListErrorRow(phase.retry) } }
                    HLLoadPhase.Empty -> item(key = "empty") {
                        HLLazyBlock { HlStateFreeArea { HLEmptyState(VisitsPresentation.procedureSymbol, localizedString("visits.procedures.empty")) } }
                    }
                    HLLoadPhase.Loaded -> for (group in VisitYearGroup.groups(store.procedures)) {
                        hlSection(group.visits, key = { it.id }, headerKey = "year.${group.id}", header = { HLSectionHeader(group.title, rank = HLSectionRank.group) }) { visit ->
                            HlRowLink({ open(VisitRoute(visit.id)) }, Modifier.testTag("visits.procedures.row")) {
                                HLRow(
                                    VisitsPresentation.procedureTitle(visit), detail = VisitsPresentation.procedureDetail(visit),
                                    leading = { HLRowGlyph(VisitsPresentation.procedureSymbol) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The visits of one year, in the order they came. */
data class VisitYearGroup(val id: Int, val title: String, val visits: List<Visit>) {
    companion object {
        fun groups(visits: List<Visit>, zone: ZoneId = HLClock.zone()): List<VisitYearGroup> =
            visits.groupBy { it.occurredAt.atZone(zone).year }.map { (year, rows) -> VisitYearGroup(year, year.toString(), rows) }
    }
}

// inlined: HLAsyncListScreen, hlFreeAreaListRow, hlFormRowSurface: the phases above and HLLazyBlock
// inlined: VisitDetailScreen: MoreRoute, the stack belongs to the shell
