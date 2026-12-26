package dev.healthlog.android.screens.nutrition

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.models.EnergyBalanceDTO
import dev.healthlog.android.repositories.EnergyBalanceRepository
import dev.healthlog.android.repositories.summary
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** The balance of energy. The row of the list and the page behind it show this one state. */
class EnergyBalanceModel {
    sealed interface State {
        data object Idle : State

        /** Switched off, a server without it, or nothing eaten in the whole window. */
        data object Hidden : State

        data class Loaded(val balance: EnergyBalanceDTO) : State

        data object Failed : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set
    private var fetch: (suspend () -> EnergyBalanceDTO)? = null

    suspend fun load(fetch: suspend () -> EnergyBalanceDTO) {
        this.fetch = fetch
        reload()
    }

    suspend fun reload() {
        val read = fetch ?: return
        state = try {
            state(`for` = read())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            state(after = error) ?: return
        }
    }

    companion object {
        fun state(`for`: EnergyBalanceDTO): State = if (`for`.hasIntake) State.Loaded(`for`) else State.Hidden

        /** Null leaves what is shown: a read that was called off changes nothing. */
        fun state(after: Throwable): State? = when {
            after is CancellationException || after is HLError.Canceled -> null
            EnergyBalanceRepository.hidesCard(after) -> State.Hidden
            else -> State.Failed
        }
    }
}

/** The words of the page. Every figure is the server's. */
object EnergyBalanceFormat {
    const val unit = "kcal"

    fun signedNumber(value: Double): String = HLValueFormat.signedNumber(value, fractionDigits = 0..0)

    /** With its sign and never in a colour: less than was spent is the aim of one person and a warning for another. */
    fun signedKcal(value: Double): String = "${signedNumber(value)} $unit"

    fun kcal(value: Double): String = HLValueFormat.number(value, fractionDigits = 0..0)

    /** What the figure at the top is a mean of. */
    fun headlineMeta(balance: EnergyBalanceDTO): String {
        val days = balance.summary.daysWithBalance
        return when {
            balance.headlineIsTrend -> localized("nutrients.energyBalance.trendMeta")
            days == 1 -> localized("nutrients.energyBalance.meanMeta.one")
            else -> localized("nutrients.energyBalance.meanMeta %lld", days)
        }
    }

    /** The same, short enough for the row. */
    fun rowDetail(balance: EnergyBalanceDTO): String {
        val days = balance.summary.daysWithBalance
        return when {
            balance.headlineKcal == null -> localized("nutrients.energyBalance.row.none")
            balance.headlineIsTrend -> localized("nutrients.energyBalance.row.trend")
            days == 1 -> localized("nutrients.energyBalance.row.mean.one")
            else -> localized("nutrients.energyBalance.row.mean %lld", days)
        }
    }

    fun means(balance: EnergyBalanceDTO): String? {
        val intake = balance.summary.meanIntakeKcal ?: return null
        val used = balance.summary.meanExpenditureKcal ?: return null
        val days = balance.summary.daysWithBalance
        return if (days == 1) localized("nutrients.energyBalance.means.one %@ %@", kcal(intake), kcal(used)) else localized("nutrients.energyBalance.means %lld %@ %@", days, kcal(intake), kcal(used))
    }

    fun dayLine(day: EnergyBalanceDTO.Day): String? =
        localized("nutrients.energyBalance.dayLine %@ %@", kcal(day.intakeKcal ?: return null), kcal(day.expenditureKcal ?: return null))

    fun missing(reason: EnergyBalanceDTO.MissingReason): String = when (reason) {
        EnergyBalanceDTO.MissingReason.needsProfile -> localized("nutrients.energyBalance.needsProfile")
        EnergyBalanceDTO.MissingReason.needsExpenditure -> localized("nutrients.energyBalance.needsExpenditure")
    }

    fun estimatedNote(balance: EnergyBalanceDTO): String? = when (val count = balance.estimatedDayCount) {
        0 -> null
        1 -> localized("nutrients.energyBalance.estimated.one")
        else -> localized("nutrients.energyBalance.estimated %lld", count)
    }

    /** Today and yesterday by name. The server cuts its days in the zone of the account, so that zone says which day is today. */
    fun dayTitle(day: EnergyBalanceDTO.Day, now: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone): String = when (day.day) {
        ProfileDay.key(now, timeZone) -> localized("Today")
        ProfileDay.key(now.atZone(timeZone).minusDays(1).toInstant(), timeZone) -> localized("Yesterday")
        else -> CalendarDate.localDay(day.day)?.let { HLDateFormat.date(it) } ?: day.day
    }
}
