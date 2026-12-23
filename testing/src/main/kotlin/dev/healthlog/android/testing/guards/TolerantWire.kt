package dev.healthlog.android.testing.guards

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializerOrNull

/**
 * Finds enums that throw on a value they do not know: "field is full.name.of.Enum".
 *
 * The serializer Kotlin generates for an enum does that, and one new value from
 * the server then takes the whole list with it. The enum has to name a
 * `TolerantServerEnum` serializer, or the field stays a String as on iOS.
 *
 * An enum with a serializer of its own does not show in the description of a
 * class, and a hand-written decoder has no description at all. So every enum
 * that can be read is also given a value of a later version.
 */
@OptIn(ExperimentalSerializationApi::class)
fun intolerantEnums(classes: List<Class<*>>): List<String> {
    val found = sortedSetOf<String>()
    for (type in classes.filter { it.isEnum && it.isAnnotationPresent(Serializable::class.java) }) {
        val serializer = serializerOrNull(type) ?: continue
        if (runCatching { Json.decodeFromString(serializer, "\"A_VALUE_OF_A_LATER_VERSION\"") }.isFailure) found += "read alone is ${type.canonicalName}"
    }
    val visited = mutableSetOf<String>()

    fun visit(descriptor: SerialDescriptor, path: String) {
        if (descriptor.kind == SerialKind.ENUM) {
            found += "$path is ${descriptor.serialName.removeSuffix("?")}"
            return
        }
        if (descriptor.elementsCount > 0 && descriptor.kind !is kotlinx.serialization.descriptors.PolymorphicKind) {
            val container = descriptor.kind == kotlinx.serialization.descriptors.StructureKind.CLASS
            if (container && !visited.add(descriptor.serialName)) return
            descriptor.elementNames.zip(descriptor.elementDescriptors).forEach { (name, element) ->
                visit(element, if (container) "${descriptor.serialName.removeSuffix("?")}.$name" else path)
            }
        }
    }
    classes.filter { it.isAnnotationPresent(Serializable::class.java) && it.typeParameters.isEmpty() }.forEach { type ->
        serializerOrNull(type)?.descriptor?.let { visit(it, type.name) }
    }
    return found.toList()
}
