package dev.healthlog.android.repositories

import dev.healthlog.android.util.HLError

/** Repeats a write about the layout of Insights or the page about oneself. None of them creates a record. */
internal suspend fun OutboxReplayService.dispatchOverview(op: OutboxQueue.Operation) {
    val key = op.idempotencyKey
    when (op.kind) {
        OutboxKind.updateInsightsLayout -> {
            val repo = insightsLayoutRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: insightsLayoutRepo unwired")
            repo.replayUpdate(decode<OverviewPayloads.UpdateInsightsLayout>(op).layout, idempotencyKey = key)
        }
        OutboxKind.coachAboutMeAdopt -> aboutMe(op).replayAdopt(decode<OverviewPayloads.CoachAboutMeAdopt>(op).write, idempotencyKey = key)
        OutboxKind.coachAboutMeDismissQuestion ->
            aboutMe(op).replayDismiss(decode<OverviewPayloads.CoachAboutMeDismissQuestion>(op).write, idempotencyKey = key)
        else -> throw HLError.Unknown("dispatchOverview received unexpected kind ${op.kind.rawValue}")
    }
}

private fun OutboxReplayService.aboutMe(op: OutboxQueue.Operation): CoachAboutMeRepository =
    coachAboutMeRepo ?: throw HLError.Unknown("Op-Kind ${op.kind.rawValue}: coachAboutMeRepo unwired")
