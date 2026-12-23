package dev.healthlog.android.util

/**
 * The part of UserDefaults the app uses, as an interface: iOS calls the class
 * directly, `:core` must not know SharedPreferences.
 */
interface UserDefaults {
    fun string(forKey: String): String?
    fun bool(forKey: String): Boolean
    fun integer(forKey: String): Int
    fun double(forKey: String): Double
    fun stringArray(forKey: String): List<String>?
    fun contains(key: String): Boolean

    /** Takes a String, Boolean, Int, Double or a list of strings; null removes the key. */
    fun set(value: Any?, forKey: String)
    fun removeObject(forKey: String) = set(null, forKey)
}

/** Holds everything in memory. For tests and captures. */
class InMemoryUserDefaults(initial: Map<String, Any> = emptyMap()) : UserDefaults {
    private val values = initial.toMutableMap()

    override fun string(forKey: String): String? = values[forKey] as? String
    override fun bool(forKey: String): Boolean = values[forKey] as? Boolean ?: false
    override fun integer(forKey: String): Int = values[forKey] as? Int ?: 0
    override fun double(forKey: String): Double = values[forKey] as? Double ?: 0.0

    @Suppress("UNCHECKED_CAST")
    override fun stringArray(forKey: String): List<String>? = values[forKey] as? List<String>
    override fun contains(key: String): Boolean = key in values

    override fun set(value: Any?, forKey: String) {
        if (value == null) values.remove(forKey) else values[forKey] = value
    }
}
