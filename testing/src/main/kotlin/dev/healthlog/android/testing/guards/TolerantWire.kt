package dev.healthlog.android.testing.guards

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.serializerOrNull

/**
 * Finds enums that throw on a value they do not know.
 *
 * The serializer Kotlin generates for an enum does that, and one new value from
 * the server then takes the whole list with it. The enum has to name a
 * `TolerantServerEnum` serializer, or the field stays a String as on iOS.
 */
@OptIn(ExperimentalSerializationApi::class)
fun intolerantEnums(classes: List<Class<*>>): List<String> {
    val found = sortedSetOf<String>()
    val visited = mutableSetOf<String>()

    fun visit(descriptor: SerialDescriptor, path: String) {
        if (descriptor.kind == SerialKind.ENUM) {
            found += "$path is ${descriptor.serialName.removeSuffix("?").substringAfterLast('.')}"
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
