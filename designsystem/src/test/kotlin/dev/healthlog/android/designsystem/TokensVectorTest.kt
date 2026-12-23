package dev.healthlog.android.designsystem

import androidx.compose.ui.graphics.Color
import java.io.File
import java.lang.reflect.Modifier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Every token against the value the Swift code has for it (port/vectors/tokens.sh).
 * The colours of the asset catalogue are numbers in a file, which port/tokens.py
 * copies and compares.
 */
class TokensVectorTest {
    private val expected = Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "tokens.json").readText()).jsonObject

    private fun rows(key: String): JsonObject = expected.getValue(key).jsonObject

    /** `HLSpace.md`, read by name. A `Dp` arrives as its number, a `Color` as its packed bits. */
    private fun token(path: String): Any {
        val (owner, name) = path.split('.')
        val type = Class.forName("dev.healthlog.android.designsystem.$owner")
        val getter = type.methods.firstOrNull { it.name.substringBefore('-') == "get" + name.replaceFirstChar(Char::uppercase) }
        if (getter != null) return getter.invoke(if (Modifier.isStatic(getter.modifiers)) null else type.getField("INSTANCE").get(null))!!
        return type.getField(name).get(null)!!
    }

    @Test
    fun `measures are the numbers of iOS`() {
        val rows = rows("measures")
        assertEquals(69, rows.size)
        assertEquals(
            rows.mapValues { it.value.jsonPrimitive.double.toFloat() },
            rows.mapValues { (path, _) -> (token(path) as Number).toFloat() },
        )
    }

    @Test
    fun `colours are the values of iOS`() {
        val rows = rows("colors")
        assertEquals(24, rows.size)
        for ((path, value) in rows) {
            val color = Color((token(path) as Long).toULong())
            val channels = listOf(color.red, color.green, color.blue, color.alpha)
            // Both sides store eight bits per channel of a colour written in hexadecimal.
            value.jsonArray.map { it.jsonPrimitive.double }.zip(channels).forEach { (ios, here) -> assertEquals(path, ios, here.toDouble(), 0.5 / 255) }
        }
    }

    @Test
    fun `text roles are set as on iOS`() {
        val rows = rows("roles")
        assertEquals(rows.keys, HLTextRole.entries.mapTo(mutableSetOf()) { it.name })
        for (role in HLTextRole.entries) {
            val row = rows.getValue(role.name).jsonObject
            val spec = role.spec
            fun text(key: String) = row.getValue(key).jsonPrimitive.content
            fun number(key: String) = row.getValue(key).jsonPrimitive.double.toFloat()
            assertEquals(role.name, text("style"), spec.style.name)
            assertEquals(role.name, text("weight"), spec.weight.name)
            assertEquals(role.name, text("design"), spec.design.name)
            assertEquals(role.name, text("tone"), spec.tone.name)
            assertEquals(role.name, row.getValue("fixedDigits").jsonPrimitive.boolean, spec.fixedDigits)
            assertEquals(role.name, row.getValue("isHeading").jsonPrimitive.boolean, role.isHeading)
            assertEquals(role.name, number("before"), spec.before.value)
            assertEquals(role.name, number("after"), spec.after.value)
        }
    }
}
