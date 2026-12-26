package dev.healthlog.android

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.iso8601
import dev.healthlog.android.util.swiftDescription
import java.lang.reflect.Modifier
import java.time.Instant

/**
 * Everything a value holds, a line for each: "asks[0].kind" is "WEIGHT".
 * `tools/overview/Sources/overview/Tell.swift` says the same about the value of
 * iOS, so a field that is missing, left empty or read wrong shows by its name.
 */
internal fun tell(value: Any?): Map<String, String> = buildMap { tell(value, "", this) }

private fun tell(value: Any?, path: String, told: MutableMap<String, String>) {
    when (value) {
        null -> told[path] = "nil"
        is Instant -> told[path] = iso8601(value)
        is Set<*> -> told[path] = value.map(::word).sorted().joinToString(",")
        is Collection<*> -> {
            if (value.isEmpty()) told[path] = "[]"
            value.forEachIndexed { index, element -> tell(element, "$path[$index]", told) }
        }
        is Map<*, *> -> {
            if (value.isEmpty()) told[path] = "[]"
            value.forEach { (key, element) -> tell(element, "$path[${word(key)}]", told) }
        }
        else -> {
            val plain = plain(value)
            if (plain != null) told[path] = plain else tellFields(value, path, told)
        }
    }
}

/** The text of a value without fields, null for one with some. */
private fun plain(value: Any): String? = when (value) {
    is Double -> value.swiftDescription()
    is Number, is Boolean, is CharSequence -> value.toString()
    is RawRepresentable -> value.rawValue
    else -> when {
        value.javaClass.packageName.startsWith("java.") -> value.toString()
        // Also a Swift enum with numbers, or with a case for the unknown.
        else -> value.javaClass.methods.firstOrNull { it.name == "getRawValue" && it.parameterCount == 0 }?.invoke(value)?.toString()
            ?: (value as? Enum<*>)?.name
    }
}

private fun word(value: Any?): String = value?.let(::plain) ?: "$value"

private fun tellFields(value: Any, path: String, told: MutableMap<String, String>) {
    val type = value.javaClass
    val fields = generateSequence<Class<*>>(type) { it.superclass }.flatMap { it.declaredFields.toList() }
        .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic && '$' !in it.name }.onEach { it.isAccessible = true }.toList()
    // A case of a sealed type stands inside it and has its name.
    if (type.declaringClass?.isAssignableFrom(type) == true) {
        told[path] = type.simpleName.replaceFirstChar { it.lowercase() }
        fields.forEachIndexed { index, field -> tell(field.get(value), "$path#$index", told) }
    } else {
        for (field in fields) tell(field.get(value), if (path.isEmpty()) field.name else "$path.${field.name}", told)
    }
}

/** Fields iOS has since the recording was made (365). An answer from then leaves them empty. */
private val newerThanTheRecording = Regex("""(share\.(labels|groupDescriptors\[\d+]\.label)|heroRingsVersion|\.label)$""")

/** What differs, one line each. */
internal fun differences(ios: Map<String, String>, here: Map<String, String>): List<String> = (ios.keys + here.keys).sorted()
    .filter { ios[it] != here[it] }.filterNot { it !in ios && here[it] in setOf("nil", "[]") && newerThanTheRecording.containsMatchIn(it) }
    .map { "$it: iOS ${ios[it] ?: "has none"}, here ${here[it] ?: "none"}" }
