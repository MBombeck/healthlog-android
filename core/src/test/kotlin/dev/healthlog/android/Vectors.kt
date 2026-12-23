package dev.healthlog.android

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Values the Swift code computed, see port/vectors. */
internal object Vectors {
    private fun load(name: String): JsonObject =
        Json.parseToJsonElement(File(System.getProperty("healthlog.vectors"), "$name.json").readText()).jsonObject

    private val foundation = load("foundation")
    val stringNames = load("string-names")

    fun rows(name: String): List<JsonObject> = (foundation.getValue(name) as JsonArray).map { it.jsonObject }.also { check(it.isNotEmpty()) }
}
