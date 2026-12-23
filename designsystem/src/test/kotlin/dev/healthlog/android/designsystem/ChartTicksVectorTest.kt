package dev.healthlog.android.designsystem

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The ticks and domains Swift Charts chooses on its own, written by the running framework (`port/vectors/charts.sh`). */
class ChartTicksVectorTest {
    private val values = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "chart-ticks.json").readText()).jsonObject

    private data class Row(val low: Double, val high: Double, val count: Int, val ticks: List<Double>)

    private fun rows(name: String) = values.getValue(name).jsonArray.map { it.jsonObject }.map { row ->
        Row(
            row.getValue("low").jsonPrimitive.double,
            row.getValue("high").jsonPrimitive.double,
            row.getValue("count").jsonPrimitive.int,
            row.getValue("ticks").jsonArray.map { it.jsonPrimitive.double },
        )
    }

    @Test
    fun `the ticks of a domain`() {
        val wrong = rows("ticks").filter { row -> automaticTicks(row.low..row.high, row.count) != row.ticks }
        assertEquals(emptyList<String>(), wrong.map { "$it, here ${automaticTicks(it.low..it.high, it.count)}" })
    }

    @Test
    fun `the domain of values nobody names one for`() {
        // `low` is the highest value, `high` the end of the axis.
        val wrong = rows("domains").filter { row -> automaticDomain(listOf(row.low, row.low * 0.9)) != 0.0..row.high }
        assertEquals(emptyList<String>(), wrong.map { "$it, here ${automaticDomain(listOf(it.low))}" })
    }
}
