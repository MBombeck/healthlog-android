package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDiaryDTO
import dev.healthlog.android.models.seizures.SeizureDurationSource
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureOnsetPrecision
import dev.healthlog.android.models.seizures.SeizureRescueDoseCreate
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureRescueDosePatch
import dev.healthlog.android.models.seizures.SeizureRescueEffect
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.models.seizures.SeizureTypeWrite
import dev.healthlog.android.repositories.SeizuresRepository
import dev.healthlog.android.services.CreateAttempt
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.services.IdempotencyKey
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.timeIntervalSince
import dev.healthlog.android.util.tryOrNull
import java.io.File
import java.time.Instant
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** The timer of a seizure: when it began, the type picked for it, the rescue doses, and the key under which it is sent once. */
data class SeizureTimerState(
    val startedAt: Instant,
    val typeProfileId: String?,
    val rescue: List<SeizureRescueDoseCreate> = emptyList(),
    val idempotencyKey: IdempotencyKey = IdempotencyKey(),
    /** The first stop sets it, and nothing moves it again. */
    val stoppedAt: Instant? = null,
) {
    /** False once it was stopped, also while the seizure still waits to be saved. */
    val isRunning: Boolean get() = stoppedAt == null

    /** Whole seconds up to [at], or up to the stop. */
    fun elapsed(at: Instant): Int {
        val end = stoppedAt?.let { minOf(it, at) } ?: at
        return maxOf(0, floor(end.timeIntervalSince(startedAt)).toInt())
    }

    /** The seizure a stop sends: the exact start and the measured duration, at least one second. */
    fun write(stoppedAt: Instant): SeizureEventWrite {
        val end = this.stoppedAt ?: stoppedAt
        return SeizureEventWrite(
            mode = SeizureEventWrite.Mode.create,
            typeProfileId = typeProfileId,
            onsetAt = SeizureDateFormat.wire(startedAt),
            onsetPrecision = SeizureOnsetPrecision.exact,
            durationSec = maxOf(1, end.timeIntervalSince(startedAt).rounded().toInt()),
            durationSource = SeizureDurationSource.timed,
            witnessed = true,
            rescueDoses = rescue,
        )
    }
}

/** Keeps the running timer when the app is closed: one small file that no backup takes along. */
internal class SeizureTimerStore(private val url: File?) {
    @Serializable
    private data class Stored(
        val startedAt: Long,
        val typeProfileId: String? = null,
        val rescue: List<SeizureRescueDoseCreate> = emptyList(),
        val idempotencyKey: String,
        val stoppedAt: Long? = null,
    )

    /** Without a file, or with one that cannot be read, none runs. */
    fun load(): SeizureTimerState? = tryOrNull { hlJson.decodeFromString<Stored>(url!!.readText()) }?.let {
        SeizureTimerState(
            startedAt = Instant.ofEpochMilli(it.startedAt),
            typeProfileId = it.typeProfileId,
            rescue = it.rescue,
            idempotencyKey = IdempotencyKey(raw = it.idempotencyKey),
            stoppedAt = it.stoppedAt?.let(Instant::ofEpochMilli),
        )
    }

    fun save(state: SeizureTimerState?) {
        val url = url ?: return
        if (state == null) {
            url.delete()
            return
        }
        val stored = Stored(state.startedAt.toEpochMilli(), state.typeProfileId, state.rescue, state.idempotencyKey.raw, state.stoppedAt?.toEpochMilli())
        val written = tryOrNull {
            url.parentFile?.mkdirs()
            // Through a second file, so a crash leaves the old one whole.
            val temporary = File(url.path + ".tmp")
            temporary.writeText(hlJson.encodeToString(stored))
            temporary.renameTo(url)
        }
        if (written != true) HLLog.ui.error("Seizure timer could not be kept on disk")
    }

    companion object {
        const val filename = "seizure-timer.json"
    }
}

/** The diary of seizures and its timer. After every write the whole diary is read again, because the server counts the summary and the clusters. */
class SeizuresStore internal constructor(
    private val repository: SeizuresRepository,
    private val timerStore: SeizureTimerStore,
    private val eventReadOpen: () -> Boolean = { ServerFeatureKeys.isOpen(ServerFeatureKey.seizuresEventRead) },
    private val now: () -> Instant = { HLClock.now() },
) : LogoutClearable {
    var diary: SeizureDiaryDTO? by mutableStateOf(null)
        private set
    var isLoading by mutableStateOf(false)
        private set

    /** The module is off for this record. */
    var isDisabled by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** Null while none runs. One that was stopped stays here until its seizure is saved. */
    var timer: SeizureTimerState? by mutableStateOf(timerStore.load())
        private set

    /** What the last stop recorded, for "Add details". */
    var lastRecorded: SeizureEventDTO? by mutableStateOf(null)
        private set

    /** The type offered for the next one: that of the newest seizure. */
    var pickedTypeId: String? by mutableStateOf(null)
        private set

    /** The seizures "Load more" brought from before the diary's own window, the newest first. */
    var olderEvents: List<SeizureEventDTO> by mutableStateOf(emptyList())
        private set

    /** How many days back the list goes. */
    var reachDays by mutableIntStateOf(windowDays)
        private set
    var isLoadingOlder by mutableStateOf(false)
        private set

    /** An older period holds more seizures than the server returns at once. */
    var olderTruncated by mutableStateOf(false)
        private set

    /** The seizures a link asked for and the server does not know. */
    var notFoundIDs: Set<String> by mutableStateOf(emptySet())
        private set
    var lookingUpIDs: Set<String> by mutableStateOf(emptySet())
        private set

    /** The seizures a link opened that lie outside everything else. */
    private var linked: Map<String, SeizureEventDTO> by mutableStateOf(emptyMap())
    private var generation = 0

    suspend fun load() {
        val started = generation
        isLoading = true
        try {
            val fresh = repository.diary()
            if (started != generation) return
            apply(fresh)
            isDisabled = false
            lastError = null
            refreshBeyondWindow(started)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) applyError(error)
        } finally {
            if (started == generation) isLoading = false
        }
    }

    val types: List<SeizureTypeDTO> get() = diary?.activeTypes.orEmpty()

    /** The diary's window and everything older that was loaded. */
    val events: List<SeizureEventDTO>
        get() {
            val recent = diary?.events.orEmpty()
            val known = recent.mapTo(mutableSetOf()) { it.id }
            return recent + olderEvents.filter { it.id !in known }
        }

    /** While the list does not go back three years. */
    val canLoadOlder: Boolean get() = diary != null && reachDays < SeizuresRepository.maxDiarySpanDays

    /** Another 90 days. */
    suspend fun loadOlder() {
        if (!canLoadOlder || isLoadingOlder) return
        val started = generation
        val next = minOf(reachDays + windowDays, SeizuresRepository.maxDiarySpanDays)
        val today = now()
        isLoadingOlder = true
        try {
            // One day more than needed, so none falls between the two.
            val page = repository.diary(from = daysBack(next, from = today), to = daysBack(reachDays - 1, from = today))
            if (started != generation) return
            olderEvents = merged(olderEvents, page.events)
            olderTruncated = olderTruncated || page.truncated
            reachDays = next
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) applyError(error)
        } finally {
            if (started == generation) isLoadingOlder = false
        }
    }

    fun startTimer(at: Instant = HLClock.now()) {
        if (timer != null) return
        lastRecorded = null
        keep(SeizureTimerState(startedAt = at, typeProfileId = pickedTypeId))
    }

    /** A running timer takes the type over. One that was stopped keeps its own. */
    fun pick(typeId: String?) {
        pickedTypeId = typeId
        timer?.takeIf { it.isRunning }?.let { keep(it.copy(typeProfileId = typeId)) }
    }

    /** A dose of the medication the plan names, given at [at]. */
    fun stampRescue(at: Instant = HLClock.now()) {
        val running = timer?.takeIf { it.isRunning && it.rescue.size < SeizureEventWrite.maxRescueDoses } ?: return
        val type = diary?.type(id = running.typeProfileId)?.takeIf { it.hasRescueMedication } ?: return
        keep(running.copy(rescue = running.rescue + SeizureRescueDoseCreate.fromPlan(type, givenAt = at)))
    }

    /** Nothing is recorded, and the start is lost. */
    fun discardTimer() = keep(null)

    /** Sends the seizure. The first stop fixes its end, and when the send fails the timer waits to be sent again. */
    suspend fun stopTimer(at: Instant = HLClock.now()): SeizureEventDTO? {
        var running = timer ?: return null
        if (running.isRunning) {
            running = running.copy(stoppedAt = at)
            keep(running)
        }
        val started = generation
        return try {
            val event = repository.createEvent(running.write(stoppedAt = at), idempotencyKey = running.idempotencyKey)
            if (started != generation) return null
            keep(null)
            lastRecorded = event
            lastError = null
            load()
            event
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) applyError(error)
            null
        }
    }

    fun dismissRecorded() {
        lastRecorded = null
    }

    /** What the server filed. [CreateAttempt.filed] tells whether that was [write] or an earlier try whose answer was lost. */
    suspend fun create(write: SeizureEventWrite, attempt: CreateAttempt<SeizureEventWrite>): SeizureEventDTO? =
        mutate { attempt.send(write) { sent, key -> repository.createEvent(sent, idempotencyKey = key) } }

    suspend fun update(id: String, write: SeizureEventWrite): SeizureEventDTO? = mutate { repository.updateEvent(id, write) }

    suspend fun delete(event: SeizureEventDTO): Boolean = mutate { repository.deleteEvent(event.id) } != null

    fun event(id: String): SeizureEventDTO? = diary?.events?.firstOrNull { it.id == id } ?: olderEvents.firstOrNull { it.id == id } ?: linked[id]

    /** Looks up a seizure a link opened: in the diary first, then on the server, [near] the day the link names. */
    suspend fun resolve(eventID: String, near: Instant? = null) {
        if (diary == null) load()
        if (diary == null || event(id = eventID) != null || eventID in lookingUpIDs) return
        val started = generation
        lookingUpIDs += eventID
        try {
            val found = lookUp(eventID, near)
            if (started != generation) return
            if (found != null) {
                linked += eventID to found
                notFoundIDs -= eventID
            } else {
                notFoundIDs += eventID
            }
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) applyError(error)
        } finally {
            if (started == generation) lookingUpIDs -= eventID
        }
    }

    /** As [create]. */
    suspend fun addRescueDose(eventId: String, body: SeizureRescueDoseCreate, attempt: CreateAttempt<SeizureRescueDoseCreate>): SeizureRescueDoseDTO? =
        mutate { attempt.send(body) { sent, key -> repository.addRescueDose(eventId, sent, idempotencyKey = key) } }

    suspend fun setRescueEffect(effect: SeizureRescueEffect, dose: SeizureRescueDoseDTO): Boolean =
        mutate { repository.updateRescueDose(dose.eventId, dose.id, SeizureRescueDosePatch(effect = effect)) } != null

    suspend fun deleteRescueDose(dose: SeizureRescueDoseDTO): Boolean = mutate {
        try {
            repository.deleteRescueDose(dose.eventId, dose.id)
        } catch (failure: HLError.Server) {
            // Gone already: an earlier delete whose answer was lost.
            if (!failure.refuses(404)) throw failure
        }
    } != null

    suspend fun createType(write: SeizureTypeWrite): SeizureTypeDTO? = mutate { repository.createType(write) }

    suspend fun updateType(id: String, write: SeizureTypeWrite): SeizureTypeDTO? = mutate { repository.updateType(id, write) }

    /** False, with [lastError], while seizures name the type. */
    suspend fun deleteType(type: SeizureTypeDTO): Boolean = mutate { repository.deleteType(type.id) } != null

    suspend fun updateRule(rule: SeizureClusterRule): Boolean = mutate { repository.updateSettings(rule) } != null

    override fun clearOnLogout() {
        generation += 1
        diary = null
        isLoading = false
        isDisabled = false
        lastError = null
        keep(null)
        lastRecorded = null
        pickedTypeId = null
        olderEvents = emptyList()
        reachDays = windowDays
        isLoadingOlder = false
        olderTruncated = false
        notFoundIDs = emptySet()
        lookingUpIDs = emptySet()
        linked = emptyMap()
    }

    /** One seizure from anywhere. A server without the single read is asked for the days around it, then for all it has. */
    private suspend fun lookUp(id: String, near: Instant?): SeizureEventDTO? {
        if (eventReadOpen()) return repository.event(id)
        if (near != null) {
            repository.diary(from = daysBack(2, from = near), to = daysBack(-2, from = near)).events.firstOrNull { it.id == id }?.let { return it }
        }
        val today = now()
        return repository.diary(from = daysBack(SeizuresRepository.maxDiarySpanDays, from = today), to = today).events.firstOrNull { it.id == id }
    }

    /** With a new diary, what lies beyond it is read again too, so a change shows there as well. */
    private suspend fun refreshBeyondWindow(started: Int) {
        if (reachDays > windowDays) {
            val today = now()
            val page = repository.diary(from = daysBack(reachDays, from = today), to = daysBack(windowDays - 1, from = today))
            if (started != generation) return
            olderEvents = merged(emptyList(), page.events)
            olderTruncated = page.truncated
        }
        for ((id, stored) in linked) {
            if (diary?.events?.any { it.id == id } == true || olderEvents.any { it.id == id }) continue
            val fresh = lookUp(id, near = SeizureDateFormat.parse(stored.onsetAt))
            if (started != generation) return
            if (fresh != null) {
                linked += id to fresh
            } else {
                linked -= id
                notFoundIDs += id
            }
        }
    }

    /** Every change of the timer goes to disk. */
    private fun keep(state: SeizureTimerState?) {
        timer = state
        timerStore.save(state)
    }

    /** One write, then the whole diary. Null when it failed. */
    private suspend fun <Value : Any> mutate(write: suspend () -> Value): Value? {
        val started = generation
        return try {
            val value = write()
            if (started != generation) return null
            lastError = null
            load()
            value
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (started == generation) applyError(error)
            null
        }
    }

    private fun apply(fresh: SeizureDiaryDTO) {
        diary = fresh
        val active = fresh.activeTypes
        if (pickedTypeId != null && active.any { it.id == pickedTypeId }) return
        pickedTypeId = fresh.events.firstOrNull { event -> active.any { it.id == event.typeProfileId } }?.typeProfileId ?: active.firstOrNull()?.id
    }

    private fun applyError(error: Exception) {
        if (SeizuresRepository.isSeizuresDisabled(error)) {
            isDisabled = true
            diary = null
            lastError = null
            return
        }
        HLLog.ui.error("Seizure diary request failed: $error")
        lastError = SeizureErrorWording.sentence(error)
    }

    companion object {
        /** The days one read of the diary covers by itself. */
        const val windowDays = 90

        /** [directory] is the app's own, outside every backup. */
        operator fun invoke(repository: SeizuresRepository, directory: File?): SeizuresStore =
            SeizuresStore(repository, SeizureTimerStore(directory?.resolve(SeizureTimerStore.filename)))

        private fun daysBack(days: Int, from: Instant): Instant = from.addingTimeInterval(-days * 86400.0)

        /** Each seizure once, the newest first. */
        private fun merged(held: List<SeizureEventDTO>, fresh: List<SeizureEventDTO>): List<SeizureEventDTO> =
            (held + fresh).associateBy { it.id }.values.sortedWith(compareByDescending<SeizureEventDTO> { it.onsetAt }.thenByDescending { it.id })
    }
}

/** The sentence a request that failed shows. */
internal object SeizureErrorWording {
    fun sentence(`for`: Exception): String = when {
        SeizuresRepository.isTypeInUse(`for`) -> localized("seizures.types.inUse")
        SeizuresRepository.isTypeLimit(`for`) -> localized("seizures.types.limit")
        else -> HLError.userFacingText(`for`)
    }
}
// omitted: standard, seedForTesting: the container names the directory; the tests answer the requests
// omitted: onSeizureLogged: see onSubmitted in MentalHealthStore.kt
