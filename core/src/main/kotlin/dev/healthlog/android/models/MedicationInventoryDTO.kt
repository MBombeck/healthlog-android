package dev.healthlog.android.models

import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.WireDate
import dev.healthlog.android.util.addingTimeInterval
import dev.healthlog.android.util.localized
import java.time.Instant
import kotlinx.serialization.Serializable

/** What a supply comes in. */
@Serializable(with = MedicationContainerType.Serializer::class)
enum class MedicationContainerType(override val rawValue: String) : RawRepresentable {
    pen("PEN"),
    ampoule("AMPOULE"),
    blister("BLISTER"),
    inhaler("INHALER"),
    bottle("BOTTLE"),
    other("OTHER"),

    /** One this build cannot name. Read, never offered. */
    unknown("__UNKNOWN__"),
    ;

    val id: String
        get() = rawValue

    /** The name of the symbol on iOS. The page maps it to its own. */
    val glyph: String
        get() = when (this) {
            pen -> "pencil.tip"
            ampoule -> "syringe"
            blister -> "pills"
            inhaler -> "lungs"
            bottle -> "waterbottle"
            other, unknown -> "shippingbox"
        }

    val localizedLabel: String
        get() = when (this) {
            pen -> localized("med.inventory.container.pen")
            ampoule -> localized("med.inventory.container.ampoule")
            blister -> localized("med.inventory.container.blister")
            inhaler -> localized("med.inventory.container.inhaler")
            bottle -> localized("med.inventory.container.bottle")
            other -> localized("med.inventory.container.other")
            unknown -> localized("med.inventory.container.unknown")
        }

    /** An opened pen or ampoule expires 30 days later, everything else on its printed date. */
    val usesFirstUseExpiryClock: Boolean
        get() = this == pen || this == ampoule

    val localizedExpiryRule: String
        get() = if (usesFirstUseExpiryClock) {
            localized("med.inventory.expiry.rule.firstUseClock")
        } else {
            localized("med.inventory.expiry.rule.printedOnly")
        }

    object Serializer : TolerantServerEnum<MedicationContainerType>(
        entries, unknownFallback = unknown, wireVocabulary = "medication container type",
    )

    companion object {
        /** Everything a person can choose. */
        val serverCases: List<MedicationContainerType> = entries.filter { it != unknown }

        fun expiryRule(`for`: MedicationContainerType?): String = (`for` ?: other).localizedExpiryRule
    }
}

const val medicationInventoryUnitsCap = 1000

/** One gate for every number about a supply: a broken one shows a dash and never a confident zero. */
object InventorySanity {
    const val placeholder = "—"

    /** Several containers together may well hold more than one can. */
    const val unitDisplayCeiling = medicationInventoryUnitsCap * 100.0

    fun validUnits(raw: Double): Double? = raw.takeIf { it.isFinite() && it >= 0 && it <= unitDisplayCeiling }
    fun validCount(raw: Int): Int? = raw.takeIf { it in 0..unitDisplayCeiling.toInt() }

    /** From 2000 to 50 years from now. */
    fun validDate(raw: Instant?, now: Instant = HLClock.now()): Instant? {
        val lower = Instant.ofEpochSecond(946_684_800)
        val upper = now.addingTimeInterval(50 * 365.25 * 24 * 60 * 60)
        return raw?.takeIf { it in lower..upper }
    }
}

/** Beyond the ceiling, so the gate above refuses it. */
internal val inventoryNonFiniteSentinel = InventorySanity.unitDisplayCeiling + 1

internal fun sanitizeInventoryUnits(raw: Double, field: String): Double {
    if (!raw.isFinite()) {
        HLLog.storage.warning("Inventory unit count non-finite, replacing with reject-sentinel (field=$field)")
        return inventoryNonFiniteSentinel
    }
    if (raw < 0 || raw > InventorySanity.unitDisplayCeiling) {
        HLLog.storage.warning("Inventory unit count out of plausible range (field=$field)")
    }
    return raw
}

/** One container as the server has it. Null units are unknown, not none. */
@Serializable(with = MedicationInventoryItemDTO.Serializer::class)
data class MedicationInventoryItemDTO(
    val id: String,
    val userId: String,
    val medicationId: String,
    /** `ACTIVE`, `IN_USE`, `EXPIRED`, `USED_UP`. */
    val state: String,
    val unitsTotal: Double?,
    val unitsRemaining: Double?,
    val containerType: MedicationContainerType? = null,
    val manufacturer: String? = null,
    val doseStrength: String? = null,
    val firstUseAt: Instant? = null,
    val printedExpiry: Instant? = null,
    val expiresAt: Instant? = null,
    val purchasedAt: Instant? = null,
    val notes: String? = null,
    val createdAt: Instant? = null,
    val updatedAt: Instant? = null,
) {
    internal object Serializer : HandWrittenCodable<MedicationInventoryItemDTO>("MedicationInventoryItemDTO") {
        override fun init(c: KeyedDecodingContainer): MedicationInventoryItemDTO {
            val unitsTotal = decodeNullableUnits(c, primary = "unitsTotal", legacy = "dosesTotal")
            return MedicationInventoryItemDTO(
                id = c.decode<String>("id"),
                userId = c.decodeIfPresent<String>("userId").orEmpty(),
                medicationId = c.decodeIfPresent<String>("medicationId").orEmpty(),
                state = c.decodeIfPresent<String>("state") ?: "ACTIVE",
                unitsTotal = unitsTotal,
                // Without the key at all: as much as there was.
                unitsRemaining = if (c.contains("unitsRemaining") || c.decodesUnits("dosesRemaining")) {
                    decodeNullableUnits(c, primary = "unitsRemaining", legacy = "dosesRemaining")
                } else {
                    unitsTotal
                },
                containerType = c.decodeIfPresent<MedicationContainerType>("containerType"),
                manufacturer = c.decodeIfPresent<String>("manufacturer"),
                doseStrength = c.decodeIfPresent<String>("doseStrength"),
                firstUseAt = c.decodeDateIfPresent("firstUseAt"),
                printedExpiry = c.decodeDateIfPresent("printedExpiry"),
                expiresAt = c.decodeDateIfPresent("expiresAt"),
                purchasedAt = c.decodeDateIfPresent("purchasedAt"),
                notes = c.decodeIfPresent<String>("notes"),
                createdAt = c.decodeDateIfPresent("createdAt"),
                updatedAt = c.decodeDateIfPresent("updatedAt"),
            )
        }

        private fun KeyedDecodingContainer.decodesUnits(key: String): Boolean = contains(key) && !decodeNil(key)

        private fun decodeNullableUnits(c: KeyedDecodingContainer, primary: String, legacy: String): Double? {
            if (c.contains(primary)) return if (c.decodeNil(primary)) null else sanitizeInventoryUnits(c.decode<Double>(primary), primary)
            return c.decodeIfPresent<Double>(legacy)?.let { sanitizeInventoryUnits(it, primary) }
        }
    }
}

@Serializable
data class MedicationInventoryListDTO(
    val items: List<MedicationInventoryItemDTO>,
    /** Null from an older server. */
    val summary: MedicationSupplySummary? = null,
    val meta: Meta,
) {
    @Serializable
    data class Meta(val total: Int)
}

@Serializable
data class MedicationInventoryCreate(
    /** Null for a pack nobody can count, see [Medication.isUnmeasured]. */
    val unitsTotal: Double? = null,
    val containerType: MedicationContainerType? = null,
    val manufacturer: String? = null,
    val doseStrength: String? = null,
    val printedExpiry: WireDate? = null,
    val purchasedAt: WireDate? = null,
    val notes: String? = null,
)

/** A date can be left alone, taken away or set. The other fields are only ever set. */
@Serializable(with = MedicationInventoryPatch.Serializer::class)
data class MedicationInventoryPatch(
    val markAsFirstUseAt: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    val markAsUsedUp: Boolean? = null,
    val printedExpiry: RecordPatchField<Instant> = RecordPatchField.Unchanged,
    /** What is left. The server keeps it within what there was. */
    val unitsRemaining: Double? = null,
    val notes: String? = null,
) {
    internal object Serializer : HandWrittenCodable<MedicationInventoryPatch>("MedicationInventoryPatch") {
        override fun init(c: KeyedDecodingContainer) = MedicationInventoryPatch(
            markAsFirstUseAt = decodeDate(c, "markAsFirstUseAt"),
            markAsUsedUp = c.decodeIfPresent<Boolean>("markAsUsedUp"),
            printedExpiry = decodeDate(c, "printedExpiry"),
            unitsRemaining = c.decodeIfPresent<Double>("unitsRemaining"),
            notes = c.decodeIfPresent<String>("notes"),
        )

        override fun encode(value: MedicationInventoryPatch, c: KeyedEncodingContainer) {
            encodeDate(value.markAsFirstUseAt, c, "markAsFirstUseAt")
            c.encodeIfPresent(value.markAsUsedUp, "markAsUsedUp")
            encodeDate(value.printedExpiry, c, "printedExpiry")
            c.encodeIfPresent(value.unitsRemaining, "unitsRemaining")
            c.encodeIfPresent(value.notes, "notes")
        }

        private fun decodeDate(c: KeyedDecodingContainer, key: String): RecordPatchField<Instant> = when {
            !c.contains(key) -> RecordPatchField.Unchanged
            c.decodeNil(key) -> RecordPatchField.Clear
            else -> RecordPatchField.Set(c.decodeDate(key))
        }

        private fun encodeDate(field: RecordPatchField<Instant>, c: KeyedEncodingContainer, key: String) = when (field) {
            is RecordPatchField.Unchanged -> Unit
            is RecordPatchField.Clear -> c.encodeNil(key)
            is RecordPatchField.Set -> c.encodeDate(field.newValue, key)
        }
    }
}
