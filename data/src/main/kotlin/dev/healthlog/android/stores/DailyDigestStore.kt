package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.MedicationDayKey
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.repositories.DailyDigestRepository
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * What the start page says today. The page draws it as it comes. It is read
 * again when the day of the account changes, when it is five minutes old, and
 * after an answer to one of its questions.
 */
class DailyDigestStore(private val repo: DailyDigestRepository, private val defaults: UserDefaults = UserDefaults.standard) : LogoutClearable {
    var digest: DailyDigest? by mutableStateOf(null)
        private set

    /** Shown only together with a digest, whose score and rows it takes. */
    var morning: DailyMorning? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasLoadedOnce by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set

    /** An answer to the coach is on its way: its buttons rest. */
    var coachActionInFlight by mutableStateOf(false)
        private set

    var profileTimeZoneProvider: () -> ZoneId = { ProfileTimeZoneBox.shared.current }
    var now: () -> Instant = { HLClock.now() }

    /** Whether the server lists the week of blood pressure. An offer without the key would open a sheet whose save must fail. */
    var bloodPressureWeekOffered: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.bloodPressureWeek) }

    /** A server that does not list it is never asked for a morning. */
    var morningOffered: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.dailyMorning) }
    var loadedDayKey: String? = null
        private set
    private var lastLoadedAt: Instant? = null
    private var reloadAfterFlight = false

    /** The questions taken off the card before the server knows. A refused answer brings its question back. */
    var heldAskKeys: Set<String> by mutableStateOf(emptySet())
        private set

    /** Answered: the next read that starts from now on may show them again. */
    private var settledAskKeys: Set<String> = emptySet()
    private var askWasOpened = false

    /** "Later" on this phone: the row, and when it comes back. Kept over a restart. */
    var toDoHolds: Map<String, Instant> by mutableStateOf(readHolds(defaults))
        private set

    /** Moves with every clear. A read that began before it asked for the account, or the record, that left: its answer writes nothing. */
    private var generation = 0L

    /** Whether what the start page shows was read on the current day of the profile. */
    val isReadToday: Boolean
        get() = loadedDayKey == dayKey()

    private fun dayKey(): String = MedicationDayKey.string(`for` = now(), timeZone = profileTimeZoneProvider())

    /** The sentence of yesterday is worse than none: after midnight the page starts anew. */
    suspend fun refreshIfStale(minimumInterval: Double = 5.0 * 60) {
        if (loadedDayKey != null && loadedDayKey != dayKey()) {
            digest = null
            morning = null
            hasLoadedOnce = false
            heldAskKeys = emptySet()
            settledAskKeys = emptySet()
            return load()
        }
        val aged = lastLoadedAt?.let { now().timeIntervalSince(it) >= minimumInterval } ?: true
        if (digest == null || aged) load()
    }

    sealed interface Presentation {
        data object Loading : Presentation
        data class Data(val digest: DailyDigest) : Presentation
        data class Morning(val morning: DailyMorning, val digest: DailyDigest) : Presentation
        data object Hidden : Presentation
        data class Error(val error: HLError) : Presentation
    }

    /** A failed read of a page that already shows something is no error. */
    val presentation: Presentation
        get() {
            val digest = digest
            val morning = morning
            val error = error
            return when {
                digest != null && morning != null -> Presentation.Morning(morning, digest)
                digest != null -> if (digest.isEmptyDegrade) Presentation.Hidden else Presentation.Data(digest)
                !hasLoadedOnce && isLoading -> Presentation.Loading
                error != null -> Presentation.Error(error)
                else -> Presentation.Hidden
            }
        }

    /** One read at a time. */
    suspend fun load() {
        if (isLoading) return
        val started = generation
        loadOnce()
        // The server said meanwhile what it can do: the read above asked with the old answer.
        while (started == generation && reloadAfterFlight) {
            reloadAfterFlight = false
            loadOnce()
        }
    }

    suspend fun reloadAfterCapabilityChange() {
        if (isLoading) reloadAfterFlight = true else load()
    }

    private suspend fun loadOnce() {
        val started = generation
        isLoading = true
        try {
            coroutineScope {
                val morningRead = async { readMorning() }
                // Only a read that starts after an answer can show what the answer changed.
                val settled = settledAskKeys
                try {
                    val answer = repo.fetch()
                    if (started != generation) return@coroutineScope
                    digest = answer
                    heldAskKeys = heldAskKeys - settled
                    settledAskKeys = settledAskKeys - settled
                    error = null
                    loadedDayKey = dayKey()
                    lastLoadedAt = now()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Exception) {
                    if (started != generation) return@coroutineScope
                    error = failure.asHLError()
                }
                val read = morningRead.await()
                if (started != generation) return@coroutineScope
                when (read) {
                    is MorningRead.Read -> morning = read.morning
                    MorningRead.Closed -> morning = null
                    MorningRead.Failed -> Unit
                }
            }
            // Not when the read was called off: then nobody has said anything yet.
            if (started == generation) hasLoadedOnce = true
        } finally {
            // After a clear these belong to the next account's own read.
            if (started == generation) isLoading = false
        }
    }

    private sealed interface MorningRead {
        data class Read(val morning: DailyMorning?) : MorningRead

        /** The server offers none. */
        data object Closed : MorningRead

        /** The last good one stays. */
        data object Failed : MorningRead
    }

    private suspend fun readMorning(): MorningRead {
        if (!morningOffered()) return MorningRead.Closed
        return tryOrNull { MorningRead.Read(repo.fetchMorning()) } ?: MorningRead.Failed
    }

    suspend fun refresh() = load()

    /** The card goes at once. If the server did not take it, the next read says what is true. */
    suspend fun dismiss(itemKey: String) {
        val current = digest ?: return
        digest = current.copy(worthALook = current.worthALook.filter { it.itemKey != itemKey })
        if (tryOrNull { repo.dismiss(itemKey) } == null) load()
    }

    suspend fun coachCheckinKeep(planId: String) = runCoachAction { repo.coachCheckinKeep(planId) }

    suspend fun coachCheckinLetGo(planId: String) = runCoachAction { repo.coachCheckinLetGo(planId) }

    @JvmName("storeToDoHolds")
    fun setToDoHolds(holds: Map<String, Instant>) {
        toDoHolds = holds
        val stored = if (holds.isEmpty()) null else encodeJSON(holds.mapValues { it.value.toEpochMilli() }).decodeToString()
        defaults.set(stored, forKey = toDoHoldsKey)
    }

    override fun clearOnLogout() {
        generation += 1
        reloadAfterFlight = false
        setToDoHolds(emptyMap())
        digest = null
        morning = null
        error = null
        isLoading = false
        hasLoadedOnce = false
        coachActionInFlight = false
        loadedDayKey = null
        lastLoadedAt = null
        reloadAfterFlight = false
        heldAskKeys = emptySet()
        settledAskKeys = emptySet()
        askWasOpened = false
    }

    /** In the order of the server, without what was just answered. */
    val shownAsks: List<DailyAsk>
        get() = digest?.asks.orEmpty().filter {
            it.itemKey !in heldAskKeys && (it.kindToken != DailyAsk.Kind.bloodPressureWeekOffer || bloodPressureWeekOffered())
        }

    /** The question leaves at once. When [write] says that nothing was written, it comes back and nothing is read. */
    suspend fun settleAsk(itemKey: String, write: suspend () -> Boolean): Boolean {
        heldAskKeys = heldAskKeys + itemKey
        val written = try {
            write()
        } catch (cancellation: CancellationException) {
            heldAskKeys = heldAskKeys - itemKey
            throw cancellation
        }
        if (!written) {
            heldAskKeys = heldAskKeys - itemKey
            return false
        }
        settledAskKeys = settledAskKeys + itemKey
        reloadAfterCapabilityChange()
        return true
    }

    /** Put away for the rest of the day, on the server. */
    suspend fun askLater(itemKey: String, dismissKey: String): Boolean =
        settleAsk(itemKey) { tryOrNull { repo.dismiss(itemKey = dismissKey) } != null }

    fun noteAskOpened() {
        askWasOpened = true
    }

    /** Only after a question led somewhere. A plain way back asks nobody. */
    suspend fun reloadIfAskWasOpened() {
        if (!askWasOpened) return
        askWasOpened = false
        reloadAfterCapabilityChange()
    }

    private suspend fun runCoachAction(mutation: suspend () -> Unit) {
        if (coachActionInFlight) return
        coachActionInFlight = true
        try {
            // If it failed, the read below says how the plan stands.
            tryOrNull { mutation() }
            load()
        } finally {
            coachActionInFlight = false
        }
    }

    companion object {
        const val toDoHoldsKey = "hl.today.toDoHolds"

        internal fun readHolds(defaults: UserDefaults): Map<String, Instant> = defaults.string(forKey = toDoHoldsKey)
            ?.let { stored -> tryOrNull { decodeJSON<Map<String, Long>>(stored.encodeToByteArray()) } }
            .orEmpty().mapValues { Instant.ofEpochMilli(it.value) }
    }
}

// inlined: withWorthALook: `copy` of the digest
// omitted: onDidLoad, onMorningDidChange: they feed the watch and the widgets
