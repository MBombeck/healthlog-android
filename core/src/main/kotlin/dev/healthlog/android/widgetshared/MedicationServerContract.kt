package dev.healthlog.android.widgetshared

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// The server says what it can do in `features` of `GET /api/version`. A
// behaviour opens on its key and never on a version number.

enum class MedicationCapability(override val rawValue: String) : RawRepresentable {
    intakeRecordedPush("medication.intake-recorded-push"),

    /** `alreadyTaken` and `takenVia` on the single and the ingest route. */
    alreadyTaken("medication.already-taken"),

    /** The same per entry of the bulk route; the app then does not read again before a dose. */
    bulkAlreadyTaken("medication.bulk-already-taken"),

    /** An undo can name the row it saw. */
    undoPrecondition("medication.undo-precondition"),
    medicationsLastUpdated("sync.medications-last-updated"),

    /** The resolved `state` on today's rows. */
    doseState("medication.dose-state"),
    snoozeSetting("medication.snooze-setting"),
    intakeSyncVersion("medication.intake-sync-version"),

    /** The current dose is the earliest open one before any that lies ahead. */
    currentDoseOpenSlot("medication.current-dose-open-slot"),

    /** The push says when a slot is open again. */
    intakeReopened("medication.intake-reopened"),
    /** The status route refuses a take that is there already, and keeps the key of the write on the row. */
    statusAlreadyTaken("medication.status-already-taken"),

    /** A correction can name the version it saw; the server refuses it once the row has changed. */
    editPrecondition("medication.edit-precondition"),

    /** The dose history lists the slots from before the medication was entered, and says of every slot until when it counts. */
    doseHistoryEarlierSlots("medication.dose-history-earlier-slots"),
}
// omitted: liveActivityTokensPerActivity: Android has no Live Activity that takes a token

/** The keys the server reported last. Nothing reported, or another server, means closed. */
object MedicationCapabilities {
    internal const val defaultsKey = "hl.server.medicationCapabilities"

    fun record(flags: Set<MedicationCapability>, defaults: UserDefaults) =
        defaults.set(flags.map { it.rawValue }.sorted(), forKey = defaultsKey)

    fun forget(defaults: UserDefaults) = defaults.removeObject(forKey = defaultsKey)

    fun isOpen(capability: MedicationCapability, defaults: UserDefaults): Boolean =
        capability.rawValue in defaults.stringArray(forKey = defaultsKey).orEmpty()

    fun flags(inFeatures: List<String>): Set<MedicationCapability> =
        inFeatures.mapNotNull { MedicationCapability.entries.fromRawValue(it) }.toSet()
}
// omitted: legacyVersionGateKey: no build with that key ever existed on Android
// omitted: appGroupIdentifier, appGroupDefaults: one process, the app passes its own UserDefaults

/** Who recorded a dose. A word it does not know is "another device". */
enum class MedicationTakenVia {
    web,
    app,

    /** A pill box or another program with a token. */
    integration,
    telegram,
    appleHealth,
    importer,
    auto,
    other,
    ;

    companion object {
        /** Swift: `init?(wire:)`. */
        fun of(wire: String?): MedicationTakenVia? {
            if (wire.isNullOrEmpty()) return null
            return when (wire.uppercase()) {
                "WEB" -> web
                // The ledger of this device writes the second and the third for its own doses.
                "APP", "IOS", "ANDROID" -> app
                "INTEGRATION" -> integration
                "TELEGRAM" -> telegram
                "APPLE_HEALTH" -> appleHealth
                "IMPORT" -> importer
                "AUTO" -> auto
                else -> other
            }
        }
    }
}

@Serializable(with = MedicationIntakeOutcome.Serializer::class)
enum class MedicationIntakeOutcome(override val rawValue: String) : RawRepresentable {
    taken("taken"),
    skipped("skipped"),

    /** The row was deleted, reverted or moved: the slot is open again. */
    reopened("reopened"),
    ;

    /** The ledger's own file, as strict as Swift: another word makes it unreadable. */
    internal object Serializer : KSerializer<MedicationIntakeOutcome> {
        override val descriptor = PrimitiveSerialDescriptor("dev.healthlog.MedicationIntakeOutcome", PrimitiveKind.STRING)
        override fun deserialize(decoder: Decoder): MedicationIntakeOutcome = decoder.decodeString().let {
            entries.fromRawValue(it) ?: throw SerializationException("Unknown outcome $it")
        }

        override fun serialize(encoder: Encoder, value: MedicationIntakeOutcome) = encoder.encodeString(value.rawValue)
    }
}
