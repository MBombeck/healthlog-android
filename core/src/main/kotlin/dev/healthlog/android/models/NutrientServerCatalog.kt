package dev.healthlog.android.models

import dev.healthlog.android.util.HandWrittenCodable
import dev.healthlog.android.util.KeyedDecodingContainer
import dev.healthlog.android.util.KeyedEncodingContainer
import dev.healthlog.android.util.trimmingWhitespaces
import dev.healthlog.android.util.tryOrNull
import kotlinx.serialization.Serializable

// The catalogue the form for the ingredients of a supplement is made of: every
// code with its unit, its name in the language of the account, and the units an
// amount can be entered in. The server converts and keeps what was entered.

@Serializable
data class NutrientInputUnit(val unit: String, val factorToCanonical: Double)

@Serializable(with = NutrientServerCatalogEntry.Serializer::class)
data class NutrientServerCatalogEntry(
    val code: String,
    val unit: String,
    /** Empty when the server sent none. */
    val label: String,
    val syncable: Boolean = true,
    val inputUnits: List<NutrientInputUnit>,
) {
    val id: String
        get() = code

    /** The server's name, else the app's, else the code as words. */
    val displayName: String
        get() = if (label.trimmingWhitespaces().isNotEmpty()) label else NutrientDisplay.name(NutrientCode.tolerant(code), label = null) ?: ServerName.readable(code)

    val offeredUnits: List<String>
        get() = inputUnits.map { it.unit }.ifEmpty { listOf(unit) }

    internal object Serializer : HandWrittenCodable<NutrientServerCatalogEntry>("NutrientServerCatalogEntry") {
        override fun init(c: KeyedDecodingContainer) = NutrientServerCatalogEntry(
            code = c.decode<String>("code"),
            unit = c.decode<String>("unit"),
            label = tryOrNull { c.decodeIfPresent<String>("label") } ?: "",
            syncable = tryOrNull { c.decodeIfPresent<Boolean>("syncable") } ?: false,
            inputUnits = tryOrNull { c.decodeLossyArray<NutrientInputUnit>("inputUnits") }.orEmpty().filter { it.unit.isNotEmpty() },
        )

        override fun encode(value: NutrientServerCatalogEntry, c: KeyedEncodingContainer) {
            c.encode(value.code, "code")
            c.encode(value.unit, "unit")
            c.encode(value.label, "label")
            c.encode(value.syncable, "syncable")
            c.encode(value.inputUnits, "inputUnits")
        }
    }
}

/** `GET /api/nutrients/catalog` */
@Serializable(with = NutrientServerCatalog.Serializer::class)
data class NutrientServerCatalog(val entries: List<NutrientServerCatalogEntry>) {
    val ingredientEntries: List<NutrientServerCatalogEntry>
        get() = entries.filter { it.code != notAnIngredient }

    fun entry(`for`: String): NutrientServerCatalogEntry? = entries.firstOrNull { it.code == `for` }

    internal object Serializer : HandWrittenCodable<NutrientServerCatalog>("NutrientServerCatalog") {
        override fun init(c: KeyedDecodingContainer) = NutrientServerCatalog(
            tryOrNull { c.decodeLossyArray<NutrientServerCatalogEntry>("entries") }.orEmpty().filter { it.code.isNotEmpty() && it.unit.isNotEmpty() },
        )

        override fun encode(value: NutrientServerCatalog, c: KeyedEncodingContainer) = c.encode(value.entries, "entries")
    }

    companion object {
        /** Water is counted per day. */
        const val notAnIngredient = "water"
    }
}

/** What a model read from the label of a supplement. Nothing is stored until the person saves it. */
@Serializable(with = SupplementLabelProposal.Serializer::class)
data class SupplementLabelProposal(
    val lines: List<Line>,
    /** Printed lines the server found no nutrient for. */
    val unmatched: List<String> = emptyList(),
    /** For how much the label states its amounts. Shown, never stored. */
    val servingNote: String? = null,
) {
    @Serializable(with = Line.Serializer::class)
    data class Line(
        val nutrient: String,
        val amount: Double,
        val unit: String,
        /** To be held against the label. */
        val isLowConfidence: Boolean = false,
        val printedText: String = "",
    ) {
        internal object Serializer : HandWrittenCodable<Line>("SupplementLabelProposal.Line") {
            override fun init(c: KeyedDecodingContainer) = Line(
                nutrient = c.decode<String>("nutrient"),
                amount = c.decode<Double>("amount"),
                unit = c.decode<String>("unit"),
                // Anything but a clear yes.
                isLowConfidence = tryOrNull { c.decodeIfPresent<String>("confidence") } != "high",
                printedText = tryOrNull { c.decodeIfPresent<String>("printedText") } ?: "",
            )
        }
    }

    @Serializable
    private data class Unmatched(val printedText: String? = null)

    internal object Serializer : HandWrittenCodable<SupplementLabelProposal>("SupplementLabelProposal") {
        override fun init(c: KeyedDecodingContainer) = SupplementLabelProposal(
            lines = tryOrNull { c.decodeLossyArray<Line>("ingredients") }.orEmpty().filter { it.nutrient.isNotEmpty() },
            unmatched = tryOrNull { c.decodeIfPresent<List<Unmatched>>("unmatched") }.orEmpty().mapNotNull { it.printedText }
                .filter { it.trimmingWhitespaces().isNotEmpty() },
            servingNote = tryOrNull { c.decodeIfPresent<String>("servingNote") }?.takeIf { it.trimmingWhitespaces().isNotEmpty() },
        )
    }
}

// omitted: LossyUnit, Lossy, LossyLine, entry, line: `decodeLossyArray` skips what it cannot read
