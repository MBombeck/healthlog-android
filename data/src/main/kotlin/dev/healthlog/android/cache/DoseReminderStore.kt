package dev.healthlog.android.cache

import dev.healthlog.android.models.DeviceZoneHistory
import dev.healthlog.android.models.DoseAlarm
import dev.healthlog.android.models.DoseSnooze
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.NamedDoses
import dev.healthlog.android.services.MedicationReminderCompletion.ResolvedSlot
import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.tryOrNull
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * What the reminders need when nothing else runs: the medications as the
 * server last had them, what is settled, and which alarms stand. An alarm that
 * wakes the app reads this file and nothing else, no network and no database.
 */
class DoseReminderStore(private val url: File) : LogoutClearable {
    @Serializable
    data class State(
        val ownerID: String? = null,
        /** The zone of the account, as text. */
        val accountTimeZone: String? = null,
        val medications: List<Medication> = emptyList(),
        val resolved: List<ResolvedSlot> = emptyList(),
        /** When [resolved] was read. What was noted here later outweighs it. */
        val resolvedAt: WireDate? = null,
        /** On the days around today, from the server's window. */
        val resolvedBeyondToday: List<ResolvedSlot> = emptyList(),
        /** For plans whose rule the app cannot read, from the same window. */
        val named: List<NamedDoses> = emptyList(),
        val snoozes: List<DoseSnooze> = emptyList(),
        val armed: List<Armed> = emptyList(),
        /** The doses that rang and may still stand in the shade. */
        val rung: List<Rung> = emptyList(),
        /** By medication, the days of supply it was last warned at. */
        val lowSupply: Map<String, Int> = emptyMap(),
        /** The shade [rung] was compared with. Another one is empty. */
        val shade: String? = null,
        /** The zone the alarms were last planned in, and the trips before it. */
        val deviceZone: DeviceZoneHistory.Stored? = null,
        /** Null: nobody wants to be asked. */
        val mood: Mood? = null,
    )

    /** The evening question about the mood. */
    @Serializable
    data class Mood(
        val hour: Int,
        val lastEntryAt: WireDate? = null,
        val snoozedUntil: WireDate? = null,
        /** When it rings next. */
        val armedAt: WireDate? = null,
        /** The evening it last rang for, so a clock that goes back a little does not ring again. */
        val rangFor: WireDate? = null,
    )

    @Serializable
    data class Armed(
        val alarm: DoseAlarm,
        /** The random id under which the alarm of this moment is set. */
        val id: String,
        val way: ReminderLog.Way,
    )

    @Serializable
    data class Rung(
        val alarm: DoseAlarm,
        val at: WireDate,
        /** Its notification stood in the shade when the phone last looked. */
        val stands: Boolean = false,
        /** The phone was off, or its clock wrong, until its window was over. Nobody has heard of it. */
        val missed: Boolean = false,
        /** A critical one that was told to ring then, and nobody knows yet whether the phone made a sound. */
        val unheardSince: WireDate? = null,
    )

    /** The file before this one. */
    private val last = File(url.path + ".last")

    /** Null: something lies there, and neither it nor the one before can be read. Then nobody knows what is planned, which is not the same as nothing. */
    fun readOrNull(): State? = parse(url) ?: parse(last) ?: State().takeUnless { url.exists() || last.exists() }

    fun read(): State = readOrNull() ?: State()

    fun write(state: State): Boolean {
        // Only a good one takes the place of the last good one.
        if (parse(url) != null) url.renameTo(last)
        return writeWhole(hlJson.encodeToString(state), to = url)
    }

    private fun parse(file: File): State? = tryOrNull { hlJson.decodeFromString<State>(file.readText()) }

    override fun clearOnLogout() {
        last.delete()
        url.delete()
    }

    companion object {
        const val filename = "dose-reminders.json"
    }
}
