package dev.healthlog.android.testing.guards

import androidx.compose.runtime.State
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import kotlinx.coroutines.flow.StateFlow

/**
 * Names stores that do not take part in the logout.
 *
 * iOS walks the container with `Mirror`. Here every compiled class called
 * `…Store` or `…Stores` counts, so a store is seen even when nothing holds it
 * yet, or when it hides behind a computed property.
 *
 * @param clearable the interface a store has to implement
 * @param exempt stores that survive a logout, each with its reason
 */
fun storesWithoutLogout(classes: List<Class<*>>, clearable: Class<*>, exempt: Map<String, String>): List<String> {
    val stores = classes.filter { type ->
        Regex("\\w+Stores?").matches(type.simpleName) && !type.isInterface && !Modifier.isAbstract(type.modifiers)
    }
    val missing = stores.filter { !clearable.isAssignableFrom(it) && it.simpleName !in exempt }
        .map { "${it.simpleName} holds account data but does not implement ${clearable.simpleName}" }
    val stale = exempt.keys.filter { name -> stores.none { it.simpleName == name } }.map { "$it is exempt but does not exist" }
    val contradictory = stores.filter { it.simpleName in exempt && clearable.isAssignableFrom(it) }
        .map { "${it.simpleName} is exempt and clears itself" }
    return missing + stale + contradictory
}

/**
 * Checks that [clear] leaves nothing behind.
 *
 * [fill] has to change every field that can change, otherwise a field added
 * later would pass unseen. The cleared store then has to equal a new one.
 *
 * @param kept fields that keep their value on purpose, each with its reason
 */
fun <T : Any> assertClearsEverything(create: () -> T, fill: (T) -> Unit, clear: (T) -> Unit, kept: Map<String, String> = emptyMap()) {
    val fresh = state(create())
    val store = create()
    fill(store)
    val filled = state(store)
    val untouched = filled.filterKeys { it !in kept }.filter { (name, value) -> value == fresh[name] }.keys
    if (untouched.isNotEmpty()) throw AssertionError("The test does not fill $untouched")
    clear(store)
    val left = state(store).filterKeys { it !in kept }.filter { (name, value) -> value != fresh[name] }.keys
    if (left.isNotEmpty()) throw AssertionError("After the logout ${store.javaClass.simpleName} still holds $left")
}

/** Every value an instance can change: plain `var`s, Compose state, state flows, mutable collections. */
private fun state(instance: Any): Map<String, Any?> = generateSequence<Class<*>>(instance.javaClass) { it.superclass }
    .takeWhile { it != Any::class.java }
    .flatMap { it.declaredFields.asSequence() }
    .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
    .mapNotNull { field ->
        field.isAccessible = true
        val value = field.get(instance)
        val name = field.name.removeSuffix("\$delegate")
        when {
            value is State<*> -> name to value.value
            value is StateFlow<*> -> name to value.value
            field.isCollection() -> name to copy(value)
            !Modifier.isFinal(field.modifiers) -> name to value
            else -> null
        }
    }.toMap()

private fun Field.isCollection() = Collection::class.java.isAssignableFrom(type) || Map::class.java.isAssignableFrom(type)

private fun copy(value: Any?): Any? = when (value) {
    is Map<*, *> -> value.toMap()
    is Set<*> -> value.toSet()
    is Collection<*> -> value.toList()
    else -> value
}
