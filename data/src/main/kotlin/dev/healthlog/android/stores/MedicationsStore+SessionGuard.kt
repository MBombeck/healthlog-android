package dev.healthlog.android.stores

import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.forgetTodayRead
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.stores.MedicationsStore.IntakeTakenBack
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll

/** From now on the store works for the account the registry admits. Once. */
fun MedicationsStore.bindAuthenticatedSessionRegistry(registry: AuthenticatedSessionLeaseRegistry, ownerIDProvider: () -> String?) {
    check(ownsAuthenticatedSessionRegistry) { "authenticated registry already bound" }
    authenticatedSessionRegistry.invalidate()
    authenticatedSessionRegistry = registry
    authenticatedSessionOwnerProvider = ownerIDProvider
    ownsAuthenticatedSessionRegistry = false
}

/** Whose work this is, asked before the first wait. Null: nobody is signed in. */
internal fun MedicationsStore.captureAuthenticatedSessionLease(): AuthenticatedSessionLease? {
    val ownerID = authenticatedSessionOwnerProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null } ?: return null
    return authenticatedSessionRegistry.capture(ownerID = ownerID)
}

internal suspend fun MedicationsStore.authenticatedEffectIsCurrent(sessionLease: AuthenticatedSessionLease?): Boolean =
    sessionLease?.isCurrent() == true

/** A store without an account of its own goes on, but nothing begun before does. */
internal fun MedicationsStore.rotateOwnedAuthenticatedSessionBoundary() {
    if (!ownsAuthenticatedSessionRegistry) return
    authenticatedSessionRegistry.invalidate()
    authenticatedSessionRegistry.activate(ownerID = "_anonymous")
}

internal suspend fun MedicationsStore.awaitAuthenticatedSessionQuiescence() {
    listOfNotNull(medicationsFanoutTask, complianceRefreshTask).joinAll()
}

/** One check at a time, and the store's own: nobody's deadline cancels it. */
internal fun MedicationsStore.startFreshnessCheck(check: suspend () -> Unit) {
    if (contract.freshnessCheck != null) return
    contract.freshnessCheck = Task {
        check()
        contract.freshnessCheck = null
    }
}

/** Open doses are shown neutral until the server answers, for [doseConfirmationHoldCap] seconds at most. */
internal fun MedicationsStore.beginDoseHold(now: Instant = HLClock.now()) {
    val held = doseConfirmation
    val generation = held.holdGeneration + 1
    doseConfirmation = held.copy(
        holdGeneration = generation, isPending = true, pendingSince = if (held.isPending) held.pendingSince else now,
    )
    contract.doseHold?.cancel()
    contract.doseHold = Task {
        delay(MedicationsStore.doseConfirmationHoldCap.seconds)
        if (doseConfirmation.holdGeneration == generation) settleDoseHold(reason = "cap")
    }
}

/** The next account must not ask "anything new?" about this one's list. */
internal fun MedicationsStore.forgetTodayRead(): Job = Task { repo.forgetTodayRead() }

/** What the last answers said is on disk. */
internal suspend fun MedicationsStore.persistPendingCacheWrites() {
    swr?.drainPendingWrites()
}

/** The one ending of a dose that is taken back: note, row, badge, then the server. */
internal suspend fun MedicationsStore.finishIntakeTakenBack(
    takenBack: IntakeTakenBack,
    landed: Boolean,
    sessionLease: AuthenticatedSessionLease,
) {
    if (!authenticatedEffectIsCurrent(sessionLease)) return
    val slotAt = MedicationsStore.slot(of = takenBack, `in` = todayIntakes)
    forgetTake(takenBack, slotAt)
    val gone = MedicationsStore.rowsSettled(by = takenBack, slotAt = slotAt, `in` = todayIntakes)
    if (gone.isNotEmpty()) {
        bumpMutationGeneration()
        todayIntakes = todayIntakes.filter { it.id !in gone }
    }
    onIntakesDidChange?.invoke()
    swr?.let {
        // Written and not cleared: a cleared list flashes empty. And always written: the stored list has the dose as
        // taken, a read shows it first, and the button would name the next one.
        writeTodayThrough(it)
        if (!authenticatedEffectIsCurrent(sessionLease)) return
        it.invalidate(intakeSiblingKeys)
        if (!authenticatedEffectIsCurrent(sessionLease)) return
    }
    if (landed) readTodayAfterDelete()
}

fun MedicationsStore.readTodayAfterDelete(): Job = Task { load(force = true) }

/**
 * The outbox settled a dose, however it ended. A tap during the read makes its
 * answer an older one, so it is read once more, three times at most.
 */
internal suspend fun MedicationsStore.readTodayAfterOutbox() {
    dosesSettledByOutbox += 1
    // What left before the outbox was through does not know it.
    bumpMutationGeneration()
    repeat(3) {
        val generation = mutationGeneration
        load(force = true)
        if (generation == mutationGeneration) return
    }
}

/** A refused mark. Where somebody took the dose before, the row shows that one and not an open dose. A dose on another slot says nothing about this one. */
internal fun MedicationsStore.settleRefusedMark(intakeId: String, original: MedicationIntake, already: MedicationAlreadyTaken?) {
    val settled = already?.takeIf { MedicationsStore.answers(it.slot, original.slot) }?.let { MedicationsStore.alreadyTakenRow(original, it) } ?: original
    todayIntakes = todayIntakes.map { if (it.id == intakeId) settled else it }
    onIntakesDidChange?.invoke()
    if (already != null) readTodayAfterRefusal()
}

/**
 * The page still shows what the server refused to change. The reason stays on it until the next load, or nobody could read it.
 * A list from before the refusal, stored or still on its way, does not know the dose it told of and would offer it once more.
 */
internal fun MedicationsStore.readTodayAfterRefusal(): Job {
    contract.refusal = error
    // Every row of that slot, also when the mark came from a card without one.
    todayIntakes = MedicationsStore.foldingResolvedDoses(
        knownDoses(), into = todayIntakes, asOf = doseConfirmation.asOf?.let(MedicationsStore::ledgerCutoff),
        listAsOf = contract.todayListAsOf, reopenings = resolvedDoseLedger.reopenings(),
    )
    return Task {
        swr?.invalidate(listOf(todayIntakesKey))
        load(force = true)
        contract.refusal = null
    }
}

// omitted: topUpRemindersFromCache, isDoseStateConfirmed, wakeReconcileRemovesOnly: a wake in the background plans reminders, with that package
// omitted: ledgerOnlyResolvedDoses, plannerResolvedSlots: what the reminder planner reads
// inlined: readTodayKeepingNotice: readTodayAfterRefusal, which holds the notice over the read
