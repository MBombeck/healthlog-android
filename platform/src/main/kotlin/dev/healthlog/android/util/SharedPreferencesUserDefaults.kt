package dev.healthlog.android.util

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** `UserDefaults` over the file of the app. Nothing secret goes in here. */
class SharedPreferencesUserDefaults(context: Context, name: String = "dev.healthlog.defaults") : UserDefaults {
    private val file: SharedPreferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val observers = CopyOnWriteArrayList<(String) -> Unit>()

    override val keys: Set<String>
        get() = file.all.keys.toSet()

    override fun string(forKey: String): String? = file.all[forKey] as? String
    override fun bool(forKey: String): Boolean = file.all[forKey] as? Boolean ?: false
    override fun integer(forKey: String): Int = file.all[forKey] as? Int ?: 0

    /** SharedPreferences has no Double. Its bits stand in a Long. */
    override fun double(forKey: String): Double = (file.all[forKey] as? Long)?.let { Double.fromBits(it) } ?: 0.0

    /** In order, which a set of SharedPreferences would lose. */
    override fun stringArray(forKey: String): List<String>? =
        string(forKey)?.let { text -> tryOrNull { Json.decodeFromString(ListSerializer(String.serializer()), text) } }

    override fun contains(key: String): Boolean = file.contains(key)

    override fun set(value: Any?, forKey: String) {
        val editor = file.edit()
        when (value) {
            null -> editor.remove(forKey)
            is String -> editor.putString(forKey, value)
            is Boolean -> editor.putBoolean(forKey, value)
            is Int -> editor.putInt(forKey, value)
            is Double -> editor.putLong(forKey, value.toRawBits())
            is List<*> -> editor.putString(forKey, Json.encodeToString(ListSerializer(String.serializer()), value.map { it as String }))
            else -> error("No property list value: ${value.javaClass}")
        }
        editor.apply()
        observers.forEach { it(forKey) }
    }

    override fun addObserver(observer: (key: String) -> Unit) {
        observers += observer
    }
}
