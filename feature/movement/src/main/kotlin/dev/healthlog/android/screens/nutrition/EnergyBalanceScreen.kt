package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLHistoryRow
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLReadingHero
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowStatus
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.EnergyBalanceDTO
import dev.healthlog.android.util.localized

/** The balance of energy in the list of the nutrients. A read that failed keeps a quiet line with a way to try again. */
@Composable
fun EnergyBalanceSection(model: EnergyBalanceModel, open: () -> Unit) {
    when (val state = model.state) {
        is EnergyBalanceModel.State.Loaded -> Section {
            HlRowLink(open, Modifier.testTag("nutrients.energyBalance.row")) {
                HLRow(
                    localizedString("nutrients.energyBalance.title"),
                    detail = EnergyBalanceFormat.rowDetail(state.balance),
                    value = state.balance.headlineKcal?.let { EnergyBalanceFormat.signedKcal(it) },
                )
            }
        }
        EnergyBalanceModel.State.Failed -> Section(header = { HLSectionHeader(localizedString("nutrients.energyBalance.title")) }) {
            HLBlockFailure(Modifier.padding(vertical = HLSpace.xs), localizedString("nutrients.energyBalance.loadError"), retryIdentifier = "nutrients.energyBalance.retry") { model.reload() }
        }
        EnergyBalanceModel.State.Idle, EnergyBalanceModel.State.Hidden -> Unit
    }
}

/** What was eaten against what was spent: the newest trend, else the mean of the window, and under it the last whole days. Today stands first and counts for no mean. */
@Composable
fun EnergyBalanceScreen(model: EnergyBalanceModel, onBack: () -> Unit) {
    val title = localizedString("nutrients.energyBalance.title")
    HLNavigationPage(onBack, pushedHead = title) {
        HlPullToRefresh({ model.reload() }) {
            HLPage {
                HLTabHeader(title, titleIdentifier = "insights.page.header.title.energyBalance")
                when (val state = model.state) {
                    is EnergyBalanceModel.State.Loaded -> {
                        Headline(state.balance)
                        DaysSection(state.balance)
                    }
                    else -> HLEmptyState("scalemass", title)
                }
            }
        }
    }
}

object EnergyBalanceScreen {
    fun status(`for`: EnergyBalanceDTO.Day): HLRowStatus? = when {
        `for`.partial -> HLRowStatus(localized("nutrients.energyBalance.running"))
        `for`.restingEstimated -> HLRowStatus(localized("nutrients.energyBalance.restingEstimated"))
        else -> null
    }
}

@Composable
private fun Headline(balance: EnergyBalanceDTO) {
    val value = balance.headlineKcal
    val reason = balance.missingReason
    if (value != null) {
        HLSectionHeader(localizedString("nutrients.energyBalance.section.average"), rank = HLSectionRank.area)
        HLReadingHero(EnergyBalanceFormat.signedNumber(value), unit = EnergyBalanceFormat.unit, identifier = "nutrients.energyBalance.headline", details = {
            Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                Text(EnergyBalanceFormat.headlineMeta(balance), HLTextRole.note)
                EnergyBalanceFormat.means(balance)?.let { Text(it, HLTextRole.note) }
            }
        })
    } else if (reason != null) {
        HLCard { HLEmptyNote(EnergyBalanceFormat.missing(reason), Modifier.testTag("nutrients.energyBalance.missing")) }
    }
}

@Composable
private fun DaysSection(balance: EnergyBalanceDTO) {
    val days = listOfNotNull(balance.runningDay?.takeIf { it.balanceKcal != null }) + balance.listedDays()
    if (days.isEmpty()) return
    HLSectionHeader(localizedString("nutrients.energyBalance.section.days"), rank = HLSectionRank.area)
    HLCard(layout = HLCardLayout.rows) { for (day in days) key(day.id) { DayRow(day) } }
    EnergyBalanceFormat.estimatedNote(balance)?.let { Text(it, HLTextRole.footnote, Modifier.testTag("nutrients.energyBalance.estimated")) }
}

@Composable
private fun DayRow(day: EnergyBalanceDTO.Day) = HLHistoryRow(
    EnergyBalanceFormat.dayTitle(day),
    day.balanceKcal?.let { EnergyBalanceFormat.signedKcal(it) }.orEmpty(),
    Modifier.testTag("nutrients.energyBalance.day.${day.day}"),
    detail = EnergyBalanceFormat.dayLine(day),
    status = EnergyBalanceScreen.status(day),
)
// inlined: hlPushedPageHead, hlRefresh: HLNavigationPage and HlPullToRefresh
