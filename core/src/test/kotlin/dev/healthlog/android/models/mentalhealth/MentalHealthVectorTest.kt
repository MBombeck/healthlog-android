package dev.healthlog.android.models.mentalhealth

import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.VectorRow
import dev.healthlog.android.util.fromRawValue
import org.junit.Test

/** Every total of every questionnaire, and who is shown where help is, against the answers of the Swift code. */
class MentalHealthVectorTest {
    private fun VectorRow.instrument() = checkNotNull(MentalHealthInstrument.entries.fromRawValue(text("instrument")))

    @Test
    fun totals() = compare("checks", "totals") { row ->
        val instrument = row.instrument()
        val total = row.int("total")
        mapOf("band" to instrument.severityBand(forTotal = total), "talk" to instrument.needsFollowUp(forTotal = total))
    }

    @Test
    fun items() = compare("checks", "items") { row ->
        val items = row.numbers("items").map { it.toInt() }
        mapOf("total" to row.instrument().scoreTotal(items = items), "help" to row.instrument().isSafetyFlagged(items = items))
    }
}
