package dev.healthlog.android.stores

import dev.healthlog.android.models.SetupAnswer
import dev.healthlog.android.models.SetupLedger
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.repositories.SetupTransport
import dev.healthlog.android.util.HLError

/** Answers one state after the other, the last one for ever, and notes what was asked. */
class SetupTransportSpy(
    states: List<SetupState> = emptyList(),
    private val ledger: SetupLedger = SetupLedger(),
    private val failure: HLError? = null,
    private val features: List<String>? = null,
) : SetupTransport {
    val calls = mutableListOf<String>()
    private val states = ArrayDeque(states)

    private fun next(): SetupState {
        val first = states.firstOrNull() ?: throw HLError.Offline
        if (states.size > 1) states.removeFirst()
        return first
    }

    override suspend fun state(): SetupState {
        calls += "GET /api/setup"
        return next()
    }

    override suspend fun setCardDismissed(dismissed: Boolean): SetupState {
        calls += "PATCH /api/setup cardDismissed=$dismissed"
        failure?.let { throw it }
        return next()
    }

    override suspend fun ledger(): SetupLedger? {
        calls += "GET /api/auth/me"
        return ledger
    }

    override suspend fun answer(answer: SetupAnswer): SetupLedger {
        failure?.let { throw it }
        calls += "PATCH answers ${answer.step}" + if (answer is SetupAnswer.Skipped) " skipped" else ""
        return ledger
    }

    override suspend fun serverFeatures(): List<String>? = features
}

internal val ownWithCoach = listOf("you" to listOf("who", "areas", "units"), "sources" to listOf("sources"), "reminders" to listOf("reminders"), "ai" to listOf("ai"))

internal fun setupState(
    current: String?,
    segments: List<Pair<String, List<String>>> = ownWithCoach,
    status: SetupState.FlowStatus = SetupState.FlowStatus.pending,
    cardShown: Boolean = false,
    cardDismissed: Boolean = false,
    tasks: List<SetupState.TaskRow> = emptyList(),
) = SetupState(
    SetupState.Person(
        status = status,
        currentStep = current,
        segments = segments.map { (id, screens) -> SetupState.Segment(id, screens.map { SetupState.Screen(it, SetupState.ScreenStatus.pending) }) },
        planned = true,
        cardShown = cardShown,
        cardDismissed = cardDismissed,
        tasks = tasks,
    ),
)
