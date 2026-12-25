package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.DayNotableWindow
import dev.healthlog.android.models.EncounterDTO
import dev.healthlog.android.models.EncounterPreparation
import dev.healthlog.android.models.UpcomingEncounters
import dev.healthlog.android.repositories.EncountersRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CancellationException

/** The next visit, for as long as its page is open. What was read stays until the next answer. */
class NextVisitModel(
    private val fetchUpcoming: suspend () -> UpcomingEncounters,
    private val fetchNotable: suspend () -> DayNotableWindow,
    private val wording: NotableWording,
) {
    constructor(repository: EncountersRepository, wording: NotableWording) :
        this(fetchUpcoming = { repository.upcoming() }, fetchNotable = { repository.notableSinceLastVisit() }, wording = wording)

    sealed interface Phase {
        /** Nothing is shown: most often there is no visit. */
        data object Loading : Phase

        /** Nothing is booked, or nobody can say. */
        data object Hidden : Phase
        data class Loaded(val visit: NextVisit) : Phase

        /** Not for this record. */
        data class Disabled(val reason: String?) : Phase
        data object Failed : Phase
    }

    data class NextVisit(
        val visit: EncounterDTO,
        /** The oldest first. */
        val notable: List<NotableRow>,
    )

    data class NotableRow(val id: String, val date: String, val text: String)

    var phase: Phase by mutableStateOf(Phase.Loading)
        private set

    /** [focus] is the visit a notification named. True when the server answered. */
    suspend fun load(focus: String?): Boolean {
        val upcoming = try {
            fetchUpcoming()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            phase(after = error, holding = phase)?.let { phase = it }
            return LoadFreshness.arrived(despite = error)
        }
        val visit = visit(toShow = upcoming.upcoming, focus = focus)
        phase = if (visit == null) {
            Phase.Hidden
        } else {
            Phase.Loaded(NextVisit(visit, notable = notableRows(visit, isSoonest = visit.id == upcoming.upcoming.firstOrNull()?.id)))
        }
        return true
    }

    /** They belong to the soonest visit. A failure leaves the line out, the visit still stands. */
    private suspend fun notableRows(`for`: EncounterDTO, isSoonest: Boolean): List<NotableRow> {
        val preparation = `for`.preparation
        if (!isSoonest || preparation == null) return emptyList()
        val window = tryOrNull { fetchNotable() } ?: return emptyList()
        return rows(window, preparation = preparation, wording = wording)
    }

    companion object {
        const val maxNotableRows = 5

        fun visit(toShow: List<EncounterDTO>, focus: String?): EncounterDTO? {
            val planned = toShow.filter { (it.status ?: "PLANNED") == "PLANNED" }
            return planned.firstOrNull { it.id == focus } ?: planned.firstOrNull()
        }

        /** None when the server answered with another window than the heading names. */
        fun rows(window: DayNotableWindow, preparation: EncounterPreparation, wording: NotableWording): List<NotableRow> {
            if (window.from != preparation.from) return emptyList()
            val changes = window.changes.map { NotableRow(id = "change-${it.kind}-${it.id}-${it.date}", date = it.date, text = wording.change(it)) }
            val observations = window.observations.mapNotNull { row ->
                wording.observation(row)?.let { NotableRow(id = "notable-${row.date}-${row.kind}-${row.type.orEmpty()}", date = row.date, text = it) }
            }
            return (changes + observations).sortedBy { it.date }.take(maxNotableRows)
        }

        /** Null changes nothing. What is shown stays when nobody could be asked. */
        fun phase(after: Throwable, holding: Phase): Phase? = when {
            after is HLError.Canceled -> null
            after is HLError.ModuleDisabled -> Phase.Disabled(after.module)
            after is HLError.Server && after.status == 403 -> Phase.Disabled(null)
            after is HLError.Server && after.status == 404 -> Phase.Hidden
            holding is Phase.Loaded -> holding
            after == HLError.Offline || after == HLError.Unauthorized || after == HLError.ServerNotConfigured -> Phase.Hidden
            else -> Phase.Failed
        }
    }
}

/** How a row is worded. The page hands it in, so a test needs none of its texts. */
class NotableWording(
    val change: (DayNotableWindow.Change) -> String,
    /** Null leaves the row out. */
    val observation: (DayNotableWindow.Observation) -> String?,
) {
    /** The words of the app are `app`, beside the card that shows them. */
    companion object
}
