package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxPayloadCiphering.CipherError
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.decodeJSON
import dev.healthlog.android.util.encodeJSON
import dev.healthlog.android.util.fromRawValue
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Instant
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Transient
import okio.ByteString.Companion.toByteString

/**
 * What a person writes down beside a GLP-1 medication and the phone keeps: the
 * steps of the dose, side effects, pens and injection sites. iOS has a SwiftData
 * store for it; a few hundred short rows need no database, so here it is one
 * sealed file, read once and written whole.
 *
 * A file that cannot be opened right now (the key gives no answer) is left as
 * it is, and this run keeps everything in memory. One that is broken is thrown
 * away and begun anew.
 */
class GLP1LocalStore(
    /** Null: everything stays in memory. */
    private val file: File?,
    private val cipher: OutboxPayloadCiphering?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    @Serializable
    private data class Journal(
        val titrationSteps: List<TitrationStepEntrySnapshot> = emptyList(),
        val sideEffects: List<SideEffectEntrySnapshot> = emptyList(),
        val pens: List<PenInventoryEntrySnapshot> = emptyList(),
        val sites: List<InjectionSiteEntrySnapshot> = emptyList(),
    )

    private val mutex = Mutex()
    private var journal: Journal? = null
    private var staysInMemory = file == null || cipher == null

    private suspend fun <T> read(body: (Journal) -> T): T = mutex.withLock { withContext(dispatcher) { body(open()) } }

    /** Nothing changes when it cannot be written. */
    private suspend fun update(change: (Journal) -> Journal) = mutex.withLock {
        withContext(dispatcher) {
            val held = open()
            val next = change(held)
            if (next == held) return@withContext
            write(next)
            journal = next
        }
    }

    private fun open(): Journal {
        journal?.let { return it }
        val opened = if (staysInMemory || file == null || cipher == null || !file.exists()) Journal() else openFile(file, cipher)
        journal = opened
        return opened
    }

    private fun openFile(file: File, cipher: OutboxPayloadCiphering): Journal = try {
        decodeJSON<Journal>(cipher.decrypt(file.readBytes().toByteString()).toByteArray())
    } catch (failure: CipherError.KeyUnavailable) {
        HLLog.storage.error("GLP1 store cannot be opened now, this run keeps it in memory: ${failure.javaClass.simpleName}")
        staysInMemory = true
        Journal()
    } catch (failure: IOException) {
        HLLog.storage.error("GLP1 store cannot be read now, this run keeps it in memory: ${failure.javaClass.simpleName}")
        staysInMemory = true
        Journal()
    } catch (failure: CipherError) {
        discard(file, failure)
    } catch (failure: GeneralSecurityException) {
        discard(file, failure)
    } catch (failure: SerializationException) {
        discard(file, failure)
    }

    private fun discard(file: File, failure: Exception): Journal {
        HLLog.storage.error("GLP1 store is broken and begins anew: ${failure.javaClass.simpleName}")
        file.delete()
        return Journal()
    }

    private fun write(next: Journal) {
        if (staysInMemory || file == null || cipher == null) return
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeBytes(cipher.encrypt(encodeJSON(next).toByteString()).toByteArray())
        if (!part.renameTo(file)) throw IOException("the GLP1 store could not be replaced")
    }

    // MARK: - Titration

    /** The oldest first. */
    suspend fun snapshotTitrationSteps(medicationID: String): List<TitrationStepEntrySnapshot> =
        read { held -> held.titrationSteps.filter { it.medicationID == medicationID }.sortedBy { it.effectiveFrom } }

    suspend fun insertTitrationStep(entry: TitrationStepEntrySnapshot) = update { it.copy(titrationSteps = it.titrationSteps + entry) }

    suspend fun updateTitrationStep(id: String, effectiveFrom: Instant, doseMg: Double, note: String?) =
        updateTitrationStep(id) { it.copy(effectiveFrom = effectiveFrom, doseMg = doseMg, note = note) }

    private suspend fun updateTitrationStep(id: String, change: (TitrationStepEntrySnapshot) -> TitrationStepEntrySnapshot) =
        update { held -> held.copy(titrationSteps = held.titrationSteps.map { if (it.id == id) change(it) else it }) }

    suspend fun deleteTitrationStep(id: String) = update { held -> held.copy(titrationSteps = held.titrationSteps.filter { it.id != id }) }

    /** The server has it from now on. */
    suspend fun setTitrationServerID(localID: String, serverID: String) = updateTitrationStep(localID) { it.copy(serverID = serverID) }

    suspend fun deleteTitrationSteps(serverID: String) =
        update { held -> held.copy(titrationSteps = held.titrationSteps.filter { it.serverID != serverID }) }

    // MARK: - Side-effects

    /** The newest first. */
    suspend fun snapshotSideEffects(medicationID: String, sinceDays: Int): List<SideEffectEntrySnapshot> {
        val cutoff = Calendar(HLClock.zone()).dateByAddingDays(-maxOf(0, sinceDays), to = HLClock.now())
        return read { held -> held.sideEffects.filter { it.medicationID == medicationID && it.loggedAt >= cutoff }.sortedByDescending { it.loggedAt } }
    }

    suspend fun insertSideEffect(entry: SideEffectEntrySnapshot) = update { it.copy(sideEffects = it.sideEffects + entry) }

    suspend fun deleteSideEffect(id: String) = update { held -> held.copy(sideEffects = held.sideEffects.filter { it.id != id }) }

    suspend fun setSideEffectServerID(localID: String, serverID: String) =
        update { held -> held.copy(sideEffects = held.sideEffects.map { if (it.id == localID) it.copy(serverID = serverID) else it }) }

    suspend fun sideEffectServerID(localID: String): String? = read { held -> held.sideEffects.firstOrNull { it.id == localID }?.serverID }

    // MARK: - Pen inventory

    /** The newest first. */
    suspend fun snapshotPens(medicationID: String): List<PenInventoryEntrySnapshot> =
        read { held -> held.pens.filter { it.medicationID == medicationID }.sortedByDescending { it.dispensedAt } }

    suspend fun insertPen(entry: PenInventoryEntrySnapshot) = update { it.copy(pens = it.pens + entry) }

    private suspend fun updatePen(id: String, change: (PenInventoryEntrySnapshot) -> PenInventoryEntrySnapshot) =
        update { held -> held.copy(pens = held.pens.map { if (it.id == id) change(it) else it }) }

    suspend fun markPenFinished(id: String, finishedAt: Instant) = updatePen(id) { it.copy(finishedAt = finishedAt) }

    suspend fun deletePen(id: String) = update { held -> held.copy(pens = held.pens.filter { it.id != id }) }

    suspend fun setPenServerID(localID: String, serverID: String) = updatePen(localID) { it.copy(serverID = serverID) }

    suspend fun penServerID(localID: String): String? = read { held -> held.pens.firstOrNull { it.id == localID }?.serverID }

    /** A row of the server: the pen it belongs to, or a new one. */
    suspend fun upsertPenFromServer(
        serverID: String,
        medicationID: String,
        manufacturer: String,
        doseStrength: String,
        dispensedAt: Instant,
        firstUsedAt: Instant?,
        finishedAt: Instant?,
        notes: String?,
    ) = update { held ->
        val known = held.pens.firstOrNull { it.serverID == serverID }
        val row = PenInventoryEntrySnapshot(
            id = known?.id ?: UUID.randomUUID().toString().uppercase(Locale.ROOT),
            medicationID = medicationID,
            manufacturer = manufacturer,
            doseStrength = doseStrength,
            dispensedAt = dispensedAt,
            firstUsedAt = firstUsedAt,
            finishedAt = finishedAt,
            notes = notes,
            createdAt = known?.createdAt ?: HLClock.now(),
            serverID = serverID,
        )
        held.copy(pens = if (known == null) held.pens + row else held.pens.map { if (it.id == row.id) row else it })
    }

    // MARK: - Injection sites

    /** The newest first. */
    suspend fun snapshotSites(medicationID: String, limit: Int): List<InjectionSiteEntrySnapshot> =
        read { held -> held.sites.filter { it.medicationID == medicationID }.sortedByDescending { it.injectedAt }.take(maxOf(1, limit)) }

    suspend fun insertSite(entry: InjectionSiteEntrySnapshot) = update { it.copy(sites = it.sites + entry) }

    suspend fun deleteSite(id: String) = update { held -> held.copy(sites = held.sites.filter { it.id != id }) }

    // MARK: - Cascade delete

    suspend fun deleteAllForMedication(medicationID: String) = update { held ->
        Journal(
            titrationSteps = held.titrationSteps.filter { it.medicationID != medicationID },
            sideEffects = held.sideEffects.filter { it.medicationID != medicationID },
            pens = held.pens.filter { it.medicationID != medicationID },
            sites = held.sites.filter { it.medicationID != medicationID },
        )
    }

    /** The account is deleted. The file goes, whether it could be opened or not. */
    suspend fun deleteAll() = mutex.withLock {
        withContext(dispatcher) {
            journal = Journal()
            if (file != null && file.exists() && !file.delete()) throw IOException("the GLP1 store could not be deleted")
        }
    }
}

// MARK: - Snapshots

/** One step of the dose. */
@Serializable
data class TitrationStepEntrySnapshot(
    val id: String,
    val medicationID: String,
    val effectiveFrom: WireDate,
    val doseMg: Double,
    val note: String? = null,
    val createdAt: WireDate,
    /** Null while it waits to be sent. */
    val serverID: String? = null,
)

@Serializable
data class SideEffectEntrySnapshot(
    val id: String,
    val medicationID: String,
    val loggedAt: WireDate,
    val kindRaw: String,
    val severity: Int,
    val note: String? = null,
    val createdAt: WireDate,
    /** The same as [id] for one that only the server has. */
    val serverID: String? = null,
    /** The server's name for it, in memory only. */
    @Transient val entryLabel: String? = null,
    /** The server holds a note it cannot read. */
    @Transient val noteUnreadable: Boolean = false,
) {
    /** What goes to the server: the word of the taxonomy, also for an entry this app cannot name. */
    val serverEntry: String?
        get() = kind.let { if (it == null) kindRaw else it.serverEntry }

    /** The same entry, now known to the server as [serverID]. */
    fun mirrored(`as`: String): SideEffectEntrySnapshot = copy(serverID = `as`)

    /** Null for a text no version of the app has written. */
    val kind: SideEffectKind?
        get() = SideEffectKind.fromStoredRaw(kindRaw)

    /** 1 to 5, whichever scale it was stored in. */
    val likertSeverity: Int
        get() = if (SideEffectKind.isLegacyRaw(kindRaw)) SideEffectSeverityBridge.toServer(severity) else severity.coerceIn(1, 5)
}

@Serializable
data class PenInventoryEntrySnapshot(
    val id: String,
    val medicationID: String,
    val manufacturer: String,
    /** As it is printed: "1.0 mg / dose". */
    val doseStrength: String,
    val dispensedAt: WireDate,
    val firstUsedAt: WireDate? = null,
    val finishedAt: WireDate? = null,
    val notes: String? = null,
    val createdAt: WireDate,
    val serverID: String? = null,
) {
    /** Begun and not finished. */
    val isActive: Boolean
        get() = firstUsedAt != null && finishedAt == null

    val isFinished: Boolean
        get() = finishedAt != null
}

@Serializable
data class InjectionSiteEntrySnapshot(
    val id: String,
    val medicationID: String,
    val injectedAt: WireDate,
    val siteRaw: String,
    val note: String? = null,
    val createdAt: WireDate,
) {
    val site: InjectionSite?
        get() = InjectionSite.entries.fromRawValue(siteRaw)
}

// omitted: makePersistent, makeInMemory, persistentStoreURL, applyFileProtection: AppContainer names the file, the cipher seals it
